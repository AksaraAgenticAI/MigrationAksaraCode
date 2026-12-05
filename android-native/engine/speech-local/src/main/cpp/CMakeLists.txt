cmake_minimum_required(VERSION 3.22.1)
project(aksara_speech_local_probe LANGUAGES C CXX)

foreach(required SHERPA_SOURCE_DIR SHERPA_INSTALL_LIB_DIR ONNXRUNTIME_INCLUDE_DIR ONNXRUNTIME_LIB_DIR)
    if(NOT DEFINED ${required})
        message(FATAL_ERROR "${required} must be supplied by the pinned native build workflow")
    endif()
endforeach()

add_library(aksara_speech_local_jni SHARED aksara_sherpa_onnx_jni.cpp)
target_compile_features(aksara_speech_local_jni PRIVATE cxx_std_17)
target_include_directories(aksara_speech_local_jni PRIVATE
    "${SHERPA_SOURCE_DIR}/sherpa-onnx/c-api"
    "${ONNXRUNTIME_INCLUDE_DIR}"
)
target_link_libraries(aksara_speech_local_jni PRIVATE
    "${SHERPA_INSTALL_LIB_DIR}/libsherpa-onnx-c-api.so"
    "${ONNXRUNTIME_LIB_DIR}/libonnxruntime.so"
    android
    log
)
