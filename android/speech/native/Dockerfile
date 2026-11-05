# NeMo-Speech.cpp 를 Android arm64 로 크로스 컴파일하는 빌드 환경 (S15P31C101-543).
# OS 와 상관없이 같은 결과가 나오게 Linux 컨테이너에서 NDK 로 빌드한다. 사용법은 build_nemo_speech.sh
FROM ubuntu:24.04

ARG NDK_VERSION=r28c

RUN apt-get update \
    && apt-get install -y --no-install-recommends ca-certificates cmake curl git ninja-build python3 unzip file \
    && rm -rf /var/lib/apt/lists/*

# r28 부터 NDK 가 16KB 페이지 정렬을 기본으로 한다 (targetSdk 35+ 필수). 스크립트에서도 링커 옵션을 명시한다
RUN curl -fsSL -o /tmp/ndk.zip https://dl.google.com/android/repository/android-ndk-${NDK_VERSION}-linux.zip \
    && unzip -q /tmp/ndk.zip -d /opt \
    && rm /tmp/ndk.zip
ENV ANDROID_NDK=/opt/android-ndk-${NDK_VERSION}

WORKDIR /work
