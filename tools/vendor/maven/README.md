# Tink 1.16.0

The Customer build resolves the unmodified Tink Android 1.16.0 JAR and its original POM from this repository. The POM retains its original transitive dependencies. The Sonatype parent POM is included so Gradle can parse Tink metadata without fetching that parent.

The Tink JAR and POM were checked against Maven Central and the Google-hosted Maven Central mirror. Tink uses the Apache 2.0 license in `LICENSE-Tink.txt`.

```text
67f015a5b046aa9dca7673c1a0cf6b0fc6ed3532737e3db7ef6cc3da46126da8  tink-android-1.16.0.jar
491abd867dba64b2f947ceaa18980247451907c1096b1f36e1a308413e56ef3b  tink-android-1.16.0.pom
b51f8867c92b6a722499557fc3a1fdea77bdf9ef574722fe90ce436a29559454  oss-parent-7.pom
```
