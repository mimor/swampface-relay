# Swampface relay build environment: JDK 17 + Android cmdline-tools,
# platform 34, build-tools 34.0.0, plus a Gradle distribution so a fresh
# project can generate its own wrapper (gradle wrapper).
#
#   docker build -t swampface-android-build -f tools/android.Dockerfile tools
#
# See README.md for the cache volume and the build commands.
FROM eclipse-temurin:22-jdk-jammy

ARG CMDLINE_TOOLS=11076708
ARG GRADLE_VERSION=8.9

RUN apt-get update \
 && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends \
      unzip curl git ca-certificates \
 && rm -rf /var/lib/apt/lists/*

ENV ANDROID_HOME=/opt/android-sdk \
    ANDROID_SDK_ROOT=/opt/android-sdk \
    GRADLE_HOME=/opt/gradle

RUN mkdir -p $ANDROID_HOME/cmdline-tools \
 && curl -fsSL -o /tmp/clt.zip https://dl.google.com/android/repository/commandlinetools-linux-${CMDLINE_TOOLS}_latest.zip \
 && unzip -q /tmp/clt.zip -d /tmp/clt \
 && mv /tmp/clt/cmdline-tools $ANDROID_HOME/cmdline-tools/latest \
 && rm -rf /tmp/clt /tmp/clt.zip

ENV PATH=$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools:/opt/gradle/bin:$PATH

RUN yes | sdkmanager --licenses >/dev/null \
 && sdkmanager --install "platform-tools" "platforms;android-34" "build-tools;34.0.0" \
 && chmod -R a+rwX $ANDROID_HOME

RUN curl -fsSL -o /tmp/gradle.zip https://services.gradle.org/distributions/gradle-${GRADLE_VERSION}-bin.zip \
 && unzip -q /tmp/gradle.zip -d /opt \
 && mv /opt/gradle-${GRADLE_VERSION} /opt/gradle \
 && rm /tmp/gradle.zip

RUN git config --system --add safe.directory '*'

# Caches: mount a named volume at /gradle-home (GRADLE_USER_HOME).
ENV GRADLE_USER_HOME=/gradle-home
WORKDIR /work
CMD ["bash"]
