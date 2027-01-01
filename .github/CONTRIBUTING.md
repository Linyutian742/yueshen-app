# Contributing

Thanks for your interest in improving YueShen Kernel.

## Development setup

```bash
git clone https://github.com/Linyutian742/yueshen-app.git
cd yueshen-app
./gradlew assembleDebug
python3 scripts/verify.py
```

JDK 17 and Android SDK 35 (platform + build-tools 35.0.0) are required. Gradle 8.9 comes from the committed wrapper (`gradlew` + `gradle/wrapper/gradle-wrapper.jar`). The project has no third-party dependencies.

## Before opening a PR

- [ ] `python3 scripts/verify.py` passes
- [ ] `./gradlew assembleDebug` succeeds
- [ ] No `.apk`, `.aab`, `.jks`, `local.properties` or `.bat` files committed
- [ ] New behavior keeps the honest boundaries (no silent installs, no partition writes, no uploads)
- [ ] Text and config files are UTF-8 with LF line endings

## Pull requests

Open a PR to `Linyutian742/yueshen-app:main`. Keep changes focused and describe how you tested them. For bugs and feature ideas open an issue.

## License

This project uses [MIT](../LICENSE). By submitting a PR you agree your contribution is released under the same license.
