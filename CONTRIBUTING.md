# Contributing

Thanks for your interest in improving YueShen Kernel.

## Development setup

```bash
git clone https://github.com/Linyutian742/yueshen-app.git
cd yueshen-app
gradle assembleDebug
python3 scripts/verify_repo.py
python3 scripts/verify_update.py
```

JDK 17, Gradle 8.9 and Android SDK 35 are required. The project has no third-party dependencies.

## Before opening a PR

- [ ] `python3 scripts/verify_repo.py` and `python3 scripts/verify_update.py` pass
- [ ] `gradle assembleDebug` succeeds
- [ ] No `.apk`, `.aab`, `.jks`, `local.properties`, `gradle-wrapper.jar` or `.bat` files committed
- [ ] New behavior keeps the honest boundaries (no silent installs, no partition writes, no uploads)
- [ ] Text and config files are UTF-8 with LF line endings

## Pull requests

Open a PR to `Linyutian742/yueshen-app:main` and fill in the [PR template](.github/PULL_REQUEST_TEMPLATE.md). Keep changes focused and describe how you tested them.

For bugs and feature ideas use the Issue Forms under `.github/ISSUE_TEMPLATE/`.

## License

This project uses [MIT](LICENSE). By submitting a PR you agree your contribution is released under the same license.
