# Dependencies and notices

Fieldline is an independent Android implementation. It contains no executable code, artwork or UI assets from the reference APK. It uses no official Polar application branding.

- [Polar BLE SDK 6.5.0](https://github.com/polarofficial/polar-ble-sdk/tree/6.5.0) © Polar Electro Oy. See the [SDK license](app/src/main/assets/Polar_SDK_License.txt) and [third-party listing](app/src/main/assets/Polar_ThirdPartySoftwareListing.txt) bundled in the app. The JitPack AAR used in this build had SHA-256 `94bc806eae1ec2b97dca160b264937fc0bbccfd5a3727cbade4062a065fba4ea`. This release was chosen for Android 8 support. Reassess newer SDK requirements before shipping.
- [Eclipse Paho Java MQTT 1.2.5](https://github.com/eclipse-paho/paho.mqtt.java/tree/v1.2.5), Eclipse Foundation contributors. See the [EPL/EDL notice](app/src/main/assets/Paho_LICENSE.txt).
- AndroidX Core, Kotlin, RxJava 3, RxAndroid, Retrofit, OkHttp, Gson, Commons IO, Joda-Time and other runtime libraries retain their own copyright and license terms. The [Apache 2.0 text](app/src/main/assets/Apache-2.0.txt) is included. The SDK listing includes further notices such as Protocol Buffers.
- Gradle 8.13 is used for builds. The included wrapper JAR SHA-256 is `81a82aaea5abcc8ff68b3dfcb58b3c3c429378efd98e7433460610fecd7ae45f`. JUnit and Robolectric are test-only.

Use `./gradlew :app:dependencies --configuration releaseRuntimeClasspath` for the full resolved runtime dependency graph.
