cmake_minimum_required(VERSION 3.22.1)
project(aksara_local_inference LANGUAGES C CXX)

include(FetchContent)
# Capture source compilation inputs for the native license/evidence audit.
set(CMAKE_EXPORT_COMPILE_COMMANDS ON)
# Android debug APKs still need optimized inference kernels. Scope this to this
# CMake project (including the pinned ggml backend); retain debug symbols, runtime
# admission, assertions and the rest of the Android build configuration.
if(ANDROID)
    add_compile_options("$<$<CONFIG:Debug>:-O2>")
endif()
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_LLAMAFILE OFF CACHE BOOL "" FORCE)
set(GGML_BACKEND_DL OFF CACHE BOOL "" FORCE)
set(LLAMA_OPENSSL OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(GGML_BUILD_TESTS OFF CACHE BOOL "" FORCE)

if(DEFINED ENV{LLAMA_CPP_SOURCE_DIR} AND EXISTS "$ENV{LLAMA_CPP_SOURCE_DIR}/CMakeLists.txt")
    set(FETCHCONTENT_SOURCE_DIR_LLAMA_CPP "$ENV{LLAMA_CPP_SOURCE_DIR}" CACHE PATH "" FORCE)
endif()

FetchContent_Declare(
    llama_cpp
    GIT_REPOSITORY https://github.com/ggml-org/llama.cpp.git
    GIT_TAG 171527522610996f5f0acf12334e185156ca8f44
    GIT_SHALLOW FALSE
    GIT_SUBMODULES_RECURSE TRUE
)
FetchContent_MakeAvailable(llama_cpp)

# Shared CPU inference implementation, compiled in both host and ARM64 checks.
add_library(aksara_local_engine STATIC aksara_local_engine.cpp)
set_target_properties(aksara_local_engine PROPERTIES POSITION_INDEPENDENT_CODE ON)
target_compile_features(aksara_local_engine PRIVATE cxx_std_17)
target_link_libraries(aksara_local_engine PUBLIC llama)
add_executable(aksara_llama_generation_smoke aksara_llama_generation_smoke.cpp)
target_compile_features(aksara_llama_generation_smoke PRIVATE cxx_std_17)
target_link_libraries(aksara_llama_generation_smoke PRIVATE aksara_local_engine)

if(ANDROID)
    add_library(aksara_local_inference_jni SHARED aksara_local_inference_jni.cpp)
    target_compile_features(aksara_local_inference_jni PRIVATE cxx_std_17)
    target_link_libraries(aksara_local_inference_jni PRIVATE aksara_local_engine android log)
endif()

add_executable(aksara_llama_native_smoke aksara_llama_native_smoke.cpp)
target_compile_features(aksara_llama_native_smoke PRIVATE cxx_std_17)
target_link_libraries(aksara_llama_native_smoke PRIVATE llama)
