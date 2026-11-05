#!/usr/bin/env bash
# NeMo-Speech.cpp 화자 분리(diar.h C API)를 Android arm64-v8a 공유 라이브러리로 빌드한다 (S15P31C101-543).
#
# 호스트에서 (Docker 필요, OS 무관):
#   ./build_nemo_speech.sh            # 이미지 만들고 컨테이너 안에서 이 스크립트를 다시 실행
# 결과: ../speech-core/src/main/jniLibs/arm64-v8a/*.so (커밋 대상), out/arm64-v8a/lib/*.so, out/arm64-v8a/include/nemo_speech/diar.h, out/arm64-v8a/bin/nemo-speech (adb 확인용 CLI)
#
# - 공식 Android 빌드가 없어 NDK 툴체인으로 직접 빌드한다. ASR·TTS·마이크 입력은 끄고 화자 분리만
# - CPU(ggml-cpu)만. STL 은 c++_shared: 공유 라이브러리 여러 개가 C++ 객체를 주고받는다.
#   sherpa-onnx AAR 에는 libc++_shared.so 가 없어 겹치지 않는다
# - 16KB 페이지 정렬 (targetSdk 35+)
# - GGML_PATCHED=OFF 로 다시 빌드하려면: GGML_PATCHED=OFF ./build_nemo_speech.sh
set -euo pipefail

NEMO_SPEECH_TAG=v0.3.0
NEMO_SPEECH_COMMIT=20999cc921d2b14aa58708f61756a8b2e787ba20   # v0.3.0 이 가리키는 커밋
ABI="${ABI:-arm64-v8a}"                                       # 에뮬레이터용: ABI=x86_64 ./build_nemo_speech.sh
API=31                                                        # speech-core minSdk
ARM_ARCH="${ARM_ARCH:-armv8.2-a+dotprod+fp16}"                # Fold5(Snapdragon 8 Gen 2) 와 2019년 이후 폰 대부분
GGML_PATCHED="${GGML_PATCHED:-ON}"
JOBS="${JOBS:-$(nproc 2>/dev/null || echo 4)}"
IMAGE=nightingale/nemo-speech-android:r28c

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

if [ ! -f /.dockerenv ]; then
    docker build -t "$IMAGE" "$HERE"
    # Git Bash 가 /work 를 Windows 경로로 바꾸지 않게 MSYS_NO_PATHCONV
    MSYS_NO_PATHCONV=1 docker run --rm -v "$HERE:/work" \
        -e ABI="$ABI" -e ARM_ARCH="$ARM_ARCH" -e GGML_PATCHED="$GGML_PATCHED" -e JOBS="$JOBS" \
        "$IMAGE" bash /work/build_nemo_speech.sh
    # 앱에 들어갈 .so 는 speech-core 에 커밋한다. 팀원이 Docker 없이 앱을 빌드할 수 있게
    JNI="$HERE/../speech-core/src/main/jniLibs/$ABI"
    rm -rf "$JNI" && mkdir -p "$JNI" && cp "$HERE/out/jniLibs/$ABI"/*.so "$JNI/"
    exit
fi

# ---- 컨테이너 안 ----
CACHE=/work/.cache                    # 소스·중간 산출물 (gitignore)
SRC="$CACHE/nemo-speech-$NEMO_SPEECH_TAG"
OUT="/work/out/$ABI"
TOOLCHAIN="$ANDROID_NDK/build/cmake/android.toolchain.cmake"
LDFLAGS_16K="-Wl,-z,max-page-size=16384"
if [ "$ABI" = x86_64 ]; then
    NDK_TRIPLE=x86_64-linux-android
    GGML_CPU_FLAGS="-DGGML_AVX=ON -DGGML_AVX2=ON -DGGML_FMA=ON -DGGML_F16C=ON"  # 에뮬레이터 전용. 2013년 이후 PC CPU
else
    NDK_TRIPLE=aarch64-linux-android
    GGML_CPU_FLAGS="-DGGML_CPU_ARM_ARCH=$ARM_ARCH"
fi
git config --global --add safe.directory '*'

if [ ! -d "$SRC/.git" ]; then
    git clone --filter=blob:none --no-checkout https://github.com/NVIDIA/NeMo-Speech.cpp.git "$SRC"
fi
git -C "$SRC" fetch --depth 1 origin "$NEMO_SPEECH_COMMIT"
git -C "$SRC" checkout --quiet "$NEMO_SPEECH_COMMIT"
# 화자 분리에 필요한 서브모듈은 llama.cpp(ggml) 뿐
git -C "$SRC" submodule update --init --depth 1 llama.cpp

android_cmake() {
    cmake -G Ninja \
        -DCMAKE_TOOLCHAIN_FILE="$TOOLCHAIN" \
        -DANDROID_ABI="$ABI" -DANDROID_PLATFORM="android-$API" -DANDROID_STL=c++_shared \
        -DCMAKE_BUILD_TYPE=Release \
        -DCMAKE_SHARED_LINKER_FLAGS="$LDFLAGS_16K" -DCMAKE_EXE_LINKER_FLAGS="$LDFLAGS_16K" \
        "$@"
}

# 1) SentencePiece 정적 라이브러리. 업스트림 scripts/build_sentencepiece_static.sh 와 같은 커밋을 NDK 로
SPM_COMMIT=$(sed -n 's/^COMMIT=//p' "$SRC/scripts/build_sentencepiece_static.sh")
SPM_SRC="$CACHE/sentencepiece"
SPM_PREFIX="$CACHE/deps-$ABI/sentencepiece"
if [ ! -f "$SPM_PREFIX/lib/libsentencepiece.a" ]; then
    if [ ! -d "$SPM_SRC/.git" ]; then
        git clone --filter=blob:none --no-checkout https://github.com/google/sentencepiece.git "$SPM_SRC"
    fi
    git -C "$SPM_SRC" fetch --depth 1 origin "$SPM_COMMIT"
    git -C "$SPM_SRC" checkout --quiet "$SPM_COMMIT"
    android_cmake -S "$SPM_SRC" -B "$CACHE/build-sentencepiece-$ABI" \
        -DSPM_BUILD_TEST=OFF -DSPM_ENABLE_SHARED=OFF -DSPM_ENABLE_TCMALLOC=OFF
    cmake --build "$CACHE/build-sentencepiece-$ABI" --target sentencepiece-static -j "$JOBS"
    install -d "$SPM_PREFIX/lib" "$SPM_PREFIX/include"
    install -m 0644 "$CACHE/build-sentencepiece-$ABI/src/libsentencepiece.a" "$SPM_PREFIX/lib/"
    install -m 0644 "$SPM_SRC/src/sentencepiece_processor.h" "$SPM_PREFIX/include/"
fi

# 2) NeMo-Speech.cpp. 화자 분리 C API 는 ASR 런타임 라이브러리(libnemo_speech_asr_c.so)에 들어 있다
#    NDK 툴체인은 sysroot 밖을 find_library 로 찾지 않아 SentencePiece 경로를 직접 준다.
#    SentencePiece 안의 protobuf-lite 가 Android 로그(__android_log_write)를 써서 liblog 를 링크한다
BUILD="$CACHE/build-$ABI-patched-$GGML_PATCHED"
android_cmake -S "$SRC" -B "$BUILD" \
    -DCMAKE_INSTALL_PREFIX="$OUT" \
    -DNEMO_SPEECH_DEPENDENCY_PREFIX="$CACHE/deps-$ABI" \
    -DSENTENCEPIECE_STATIC_LIB="$SPM_PREFIX/lib/libsentencepiece.a" \
    -DSENTENCEPIECE_INCLUDE_DIR="$SPM_PREFIX/include" \
    -DCMAKE_CXX_STANDARD_LIBRARIES="-llog" \
    -DNEMO_SPEECH_BUILD_ASR=OFF -DNEMO_SPEECH_BUILD_DIAR=ON -DNEMO_SPEECH_BUILD_TTS=OFF \
    -DNEMO_SPEECH_BUILD_CLI=ON -DNEMO_SPEECH_BUILD_MIC_CAPTURE=OFF \
    -DNEMO_SPEECH_GGML_PATCHED="$GGML_PATCHED" \
    -DGGML_NATIVE=OFF $GGML_CPU_FLAGS -DGGML_OPENMP=OFF
cmake --build "$BUILD" -j "$JOBS"
rm -rf "$OUT"
cmake --install "$BUILD" --strip

# NDK 의 libc++_shared.so 도 같이 넣는다 (APK jniLibs 에 함께)
install -m 0644 "$ANDROID_NDK/toolchains/llvm/prebuilt/linux-x86_64/sysroot/usr/lib/$NDK_TRIPLE/libc++_shared.so" "$OUT/lib/"
"$ANDROID_NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip" --strip-unneeded "$OUT/lib/libc++_shared.so"

# 기기에서 C API 를 직접 확인하는 diar_probe (S15P31C101-544). APK 에는 안 넣는다
"$ANDROID_NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/clang" --target="$NDK_TRIPLE$API" -O2 \
    $LDFLAGS_16K -I"$OUT/include" /work/diar_probe.c -L"$OUT/lib" -lnemo_speech_asr_c -o "$OUT/bin/diar_probe"

# Kotlin 에서 부르는 JNI 래퍼 (S15P31C101-568). out/jniLibs 를 호스트에서 speech-core 로 복사한다 (호스트 NDK 불필요)
"$ANDROID_NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/clang" --target="$NDK_TRIPLE$API" -O2 -fPIC -shared \
    $LDFLAGS_16K -I"$OUT/include" /work/nemo_diar_jni.c -L"$OUT/lib" -lnemo_speech_asr_c -o "$OUT/lib/libnemo_diar_jni.so"
rm -rf "/work/out/jniLibs/$ABI" && install -d "/work/out/jniLibs/$ABI" && cp "$OUT"/lib/*.so "/work/out/jniLibs/$ABI/"

# 3) 확인: arm64 ELF, 16KB 정렬, 필요한 라이브러리
READELF="$ANDROID_NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-readelf"
for f in "$OUT"/lib/*.so "$OUT"/bin/*; do
    [ -f "$f" ] || continue
    align=$("$READELF" -lW "$f" | awk '$1=="LOAD"{print $NF}' | sort -u | tr '\n' ' ')
    needed=$("$READELF" -dW "$f" | sed -n 's/.*(NEEDED).*\[\(.*\)\]/\1/p' | tr '\n' ' ')
    printf '%-32s %8s KB  align %s  needs %s\n' "$(basename "$f")" "$(( $(stat -c %s "$f") / 1024 ))" "$align" "$needed"
done | tee "$OUT/BUILD_INFO.txt"
{
    echo "nemo-speech $NEMO_SPEECH_TAG ($NEMO_SPEECH_COMMIT), sentencepiece $SPM_COMMIT"
    echo "NDK $(basename "$ANDROID_NDK"), android-$API, $ABI, -march=$ARM_ARCH, GGML_PATCHED=$GGML_PATCHED"
} >> "$OUT/BUILD_INFO.txt"
