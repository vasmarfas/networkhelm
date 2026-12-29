# Linux AppImage launcher

The first executable in this AppImage is [AppImage type2-runtime 20251108](https://github.com/AppImage/type2-runtime/tree/20251108). It starts NetworkHelm as a separate program. The launcher and the libraries linked into it retain their own licenses. The NetworkHelm license does not apply to them.

The launcher links libfuse 3.15.0 under LGPL 2.1. The upstream launcher build modifies libfuse's mount code. Its patch is in `patches/libfuse/mount.c.diff` in the runtime archive. See `LGPL-2.1.txt`, `libfuse.txt` and the notices in the sources. The other license files in this directory cover the launcher, musl, squashfuse, libzstd and zlib.

## Rebuilding the launcher

Extract the AppImage with `--appimage-extract`. Its `appimage-licenses/source` directory contains the upstream launcher, its build scripts, the libfuse source before the patch and the squashfuse source. The upstream script `scripts/common/install-dependencies.sh` records the URLs, checksums and patch command. Use the Docker instructions in the runtime's `BUILD.md`. The library sources can be modified and the launcher relinked. You may reverse engineer the launcher for debugging such changes.

To use a compatible rebuilt launcher, run appimagetool with `--runtime-file` pointing to the replacement. For example, from the directory above the extracted AppDir on x86_64 Linux run the following command.

```sh
ARCH=x86_64 appimagetool --no-appstream --runtime-file ./runtime-x86_64 squashfs-root NetworkHelm-local.AppImage
```

On ARM64 use `ARCH=aarch64` and the matching launcher. You can also run `squashfs-root/AppRun` directly without the AppImage launcher.
