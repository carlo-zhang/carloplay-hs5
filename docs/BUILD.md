# CarloPlay HS5 构建

需要 JDK 25、Android SDK 36、Build Tools 36.0.0、NDK 28.2.13676358。

## 源码检查与构建

    ./gradlew :shared:testDebugUnitTest --tests com.shilapi.xcertplay.airplay.CarPlayTelephonyButtonTest --tests com.shilapi.xcertplay.media.AudioChannelMappingTest :common:testDebugUnitTest --tests com.shilapi.xcertplay.AudioChannelPersistenceTest :mobile:assembleDebug

输出 mobile/build/outputs/apk/debug/mobile-debug.apk。普通源码构建不配置 CarPlay 配件认证素材。

## 本地独立车机包

在本机私有目录提供 offline-mfi/identity.p8e 和 offline-mfi/certificate.p7b，并沿用车机现有安装包的签名。

    DIPLAY_PREPARED_AUTH_ASSETS_DIR=/absolute/private/prepared-assets CARLOCAR_DEBUG_KEYSTORE_PATH=/absolute/private/carlocar-debug.jks CARLOCAR_OPTIMIZE=true ./gradlew :mobile:assembleStandaloneDebug

加密认证素材与安装签名绑定。原始素材配置也由 mobile/build.gradle.kts 支持。保留现有环境变量名称以兼容本机构建配置。

也可用 tools/docker-build-android.sh，默认输出 carloplay-hs5.apk。设置 DIPLAY_SOURCE_ONLY=1 生成不配置认证素材的源码检查包。

## 混淆

CARLOCAR_OPTIMIZE=true 启用 R8 及资源裁剪。混淆映射保存在 mobile/build/outputs/mapping/debug/mapping.txt，请与具体发布 APK 对应保留。所有本机素材、签名、构建输出和 APK 由 .gitignore 排除。
