# Phone app patch (Task 3)

`0001-configurable-config-base-url.patch` is the only code change the spike makes to
[e-mission-phone](https://github.com/e-mission/e-mission-phone). It was written and tested against
upstream commit `e23d7a0a4ea3cff42f647c09b5343bdcbf35c5c4` (2026-12-04).

What it changes:

- `src/js/config/dynamicConfig.ts` adds `getConfigBaseUrl()`. It returns `EXPO_PUBLIC_CONFIG_BASE_URL`
  when that's set at build time, otherwise NREL's GitHub configs URL, and always ends with `/`.
  `fetchConfig` uses it for the non-localhost download and is now exported so it can be tested.
- `config.xml` sets the app id to `REVERSE_DOMAIN.traveldiary.spike`, so the build can't collide with
  NREL's published app. Replace `REVERSE_DOMAIN` with your university's reverse domain (for example
  `uk.ac.example`) before building.
- `src/__tests__/dynamicConfig.test.ts` adds 5 tests. With the patch applied, the full Jest suite
  passed: 41 suites, 326 tests passed, 1 todo.

## Apply it

```bash
# Fork e-mission/e-mission-phone on GitHub first, then:
git clone --recurse-submodules https://github.com/<you>/e-mission-phone.git
cd e-mission-phone
git checkout -b travel-diary-spike e23d7a0a4ea3cff42f647c09b5343bdcbf35c5c4
git am /path/to/TemuPikmin/travel-diary-spike/phone-patch/0001-configurable-config-base-url.patch
sed -i 's/REVERSE_DOMAIN/uk.ac.example/' config.xml
npm ci && npx jest
```

Expected: all suites pass. The `--recurse-submodules` flag matters: without the `locales`
submodule, every test suite fails with `Cannot find module '../../locales/...'`.

## Allow the spike host in the app's Content-Security-Policy

`public/index.html` has a Content-Security-Policy that only lets the app's webview fetch from
listed hosts. The spike host isn't one of them, so joining fails with
`Unable to download study config: TypeError: Failed to fetch`. Add it before building:

```bash
SPIKE_HOST=uni-travel-spike.southeastasia.cloudapp.azure.com
sed -i "s#https://raw.githubusercontent.com#https://raw.githubusercontent.com https://$SPIKE_HOST#" public/index.html
```

On macOS, use `sed -i ''`. The GitHub Actions build (`.github/workflows/spike-android-apk.yml`)
does this for you. Sync with the server isn't affected, because it goes through a native plugin
rather than the webview.

## Build

See `../field/PROTOCOL.md` for the Android and iOS build and install steps.

`npm run build-dev-*` makes a development bundle, which first looks for a config on
`localhost:9090`. That lookup fails on a phone and the app then falls back to
`EXPO_PUBLIC_CONFIG_BASE_URL`. The fallback is covered by a test, but the build-time inlining of
`EXPO_PUBLIC_CONFIG_BASE_URL` can only be confirmed on a real build: if joining the study fails with
an error naming `raw.githubusercontent.com`, the variable wasn't picked up.
