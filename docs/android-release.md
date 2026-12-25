# Android 客户端与正式包

在 [Releases](https://github.com/lyrnoxfan/EdgeSSH/releases/latest) 下载 `.apk` 和同名 `.sha256` 文件。适用于 Android 8.0+，包名 `com.lyrnox.edgessh`。调试包、未签名构建产物都不是正式安装包。

**从 Debug 版切换**：签名不同，Android 会阻止直接覆盖。先另行保留主机资料、登录凭据和命令片段，确认可重新登录后再处理旧包。卸载将删除本机加密数据。后续同签名正式版可以直接升级。

## 验证发布文件

```sh
sha256sum -c EdgeSSH-1.1.0.apk.sha256
apksigner verify --verbose --print-certs EdgeSSH-1.1.0.apk
```

正式签名证书 SHA-256：`6137f925f5f6859d3343de35f6e81daa0ac4087f01af99f1c00640c0622d5988`。APK 文件摘要随版本变化，证书指纹固定。

## 独立构建

从项目根目录进入 `android/`，使用 JDK 17、Android SDK Platform 37.2 和 Build Tools 36.0.0。其余依赖由 Gradle Wrapper 解析，无需安装 Node.js 或设置 Cloudflare 账户。

```sh
cd android
./gradlew :app:testDebugUnitTest :app:assembleRelease
```

默认生成 `app/build/outputs/apk/release/app-release-unsigned.apk`。CI 只验证构建，不持有正式私钥。发布者在可信设备上用同一份发布证书签名，验证后上传 APK 和摘要。不要将签名库或口令提交到任何仓库。

```sh
apksigner sign --ks "$RELEASE_KEYSTORE" --ks-key-alias edgessh \
  --out "EdgeSSH-${VERSION}.apk" app/build/outputs/apk/release/app-release-unsigned.apk
apksigner verify --verbose --print-certs "EdgeSSH-${VERSION}.apk"
sha256sum "EdgeSSH-${VERSION}.apk" > "EdgeSSH-${VERSION}.apk.sha256"
```

## 与独立仓库同步

Android 源码通过 Git subtree 合入，保留原提交历史。两仓不通过定时覆盖进行同步。在干净工作区审查上游改动后，可从项目根目录执行：

```sh
git subtree pull --prefix=android https://github.com/lyrnoxfan/EdgeSSH-Android.git main
```

独立仓库使用其自身根目录的 CI，合并仓库使用 `.github/workflows/android.yml`。正式包只签署一次，并在两仓的相同版本下发布同一文件。
