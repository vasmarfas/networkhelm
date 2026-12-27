import argparse
import json
import os
import subprocess
from urllib.parse import urlencode

LIMIT = 7
NOT_ACQUIRED = "The job was not acquired by Runner of type hosted even after multiple attempts"
CI = ".github/workflows/ci.yml"
RELEASE = ".github/workflows/release.yml"
BUILD_NAMES = {
    "Build web": "web",
    "Build desktop": "desktop",
    "Build Android": "android",
    "Build iOS": "ios",
    "Build gateway": "gateway",
    "CI on this commit": "ci",
}


def api(path):
    repo = os.environ["GITHUB_REPOSITORY"]
    return json.loads(subprocess.check_output(["gh", "api", f"repos/{repo}/{path}"]))


def failures(job):
    check = int(job["check_run_url"].rsplit("/", 1)[1])
    annotations = api(f"check-runs/{check}/annotations?per_page=100")
    return [a["message"] for a in annotations if a["annotation_level"] == "failure"]


def retry_path(run, attempt):
    if (run["path"] not in (CI, RELEASE) or run["status"] != "completed" or run["conclusion"] != "failure"
            or run["run_attempt"] != attempt or not 1 <= attempt < LIMIT):
        return None

    path = f"actions/runs/{run['id']}"
    result = api(f"{path}/attempts/{attempt}/jobs?per_page=100")
    jobs = result["jobs"]
    if len(jobs) != result["total_count"]:
        return None

    missing = []
    gate = None
    for job in jobs:
        if job["conclusion"] in ("success", "skipped"):
            continue
        if run["path"] == RELEASE and job["name"] == "Builds ready" and job["runner_id"]:
            gate = job
            continue
        if (job["conclusion"] not in ("cancelled", "failure", "startup_failure", "abandoned")
                or job["runner_id"] or job["runner_name"] or job["steps"] or failures(job) != [NOT_ACQUIRED]):
            return None
        missing.append(job)

    if not missing:
        return None
    if gate:
        # A missing runner also fails the release gate. Only accept that exact dependency report.
        names = {BUILD_NAMES.get(job["name"].split(" / ")[0]) for job in missing}
        errors = failures(gate)
        prefix = "nothing is published, not done: "
        reports = [text[len(prefix):] for text in errors if text.startswith(prefix)]
        if (None in names or gate["conclusion"] != "failure" or len(reports) != 1
                or any(not text.startswith(prefix) and text != "Process completed with exit code 1." for text in errors)
                or set(reports[0].split(", ")) != {f"{name} abandoned" for name in names}):
            return None

    if len(missing) == 1:
        return f"actions/jobs/{missing[0]['id']}/rerun"
    return f"{path}/rerun-failed-jobs"


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("run", type=int)
    parser.add_argument("attempt", type=int)
    parser.add_argument("--retry", action="store_true")
    args = parser.parse_args()
    path = f"actions/runs/{args.run}"
    run = api(path)
    retry = retry_path(run, args.attempt)
    if not args.retry:
        print("wait" if run["path"] == CI and (retry or run["run_attempt"] > args.attempt) else "stop")
        return
    if not retry:
        return

    query = urlencode({"branch": run["head_branch"], "per_page": 1})
    runs = api(f"actions/workflows/{run['workflow_id']}/runs?{query}")["workflow_runs"]
    if not runs or runs[0]["id"] != args.run:
        print("A newer run exists on this branch")
        return
    current = api(path)
    if current["run_attempt"] != args.attempt or current["status"] != "completed" or current["conclusion"] != "failure":
        return
    print(f"Runner not assigned. Requesting attempt {args.attempt + 1} of {LIMIT}: {retry}")
    subprocess.run(["gh", "api", "--method", "POST", f"repos/{os.environ['GITHUB_REPOSITORY']}/{retry}"], check=True)
    with open(os.environ["GITHUB_OUTPUT"], "a", encoding="utf-8") as out:
        print("retried=true", file=out)


if __name__ == "__main__":
    main()
