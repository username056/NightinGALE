# sherpa-onnx 는 JNI 에서 Kotlin 클래스 필드를 이름으로 읽는다
-keep class com.k2fsa.sherpa.onnx.** { *; }
# native/nemo_diar_jni.c 가 이 클래스 이름으로 함수를 찾는다
-keep class com.nightingale.speech.nemotron.NemotronNative { *; }
