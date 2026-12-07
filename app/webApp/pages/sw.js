const name = 'networkhelm-@VERSION@';

self.addEventListener('install', () => self.skipWaiting());

self.addEventListener('activate', event => {
    event.waitUntil(
        caches.keys()
            .then(keys => Promise.all(keys.filter(key => key !== name).map(key => caches.delete(key))))
            .then(() => self.clients.claim()),
    );
});

// the files of the page come from the network while it is there and are kept; kept ones stand in when it is away. The
// requests to the devices are of other origins and go past, and so does a sign-in that comes back here, with the code or
// the web token of a cloud or the address of the sign-in of Apple in its address.
const signIn = ['code', 'ckWebAuthToken', 'ckSession', 'relay'];
// a file named by the hash of its content never changes, so a kept one goes without asking the network
const hashed = /\/[0-9a-f]{20}\.(wasm|js)$/;
self.addEventListener('fetch', event => {
    const request = event.request;
    const url = new URL(request.url);
    if (request.method !== 'GET' || url.origin !== self.location.origin || signIn.some(key => url.searchParams.has(key))) return;
    const fetched = () => fetch(request)
        .then(response => {
            if (response.ok) {
                const copy = response.clone();
                caches.open(name).then(cache => cache.put(request, copy));
            }
            return response;
        });
    event.respondWith(hashed.test(url.pathname)
        ? caches.match(request).then(kept => kept || fetched())
        : fetched().catch(() => caches.match(request)));
});
