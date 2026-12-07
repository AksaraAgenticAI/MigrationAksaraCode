cmake_minimum_required(VERSION 3.22)
project(aksara_camera_accelerator LANGUAGES CXX)
find_package(ncnn CONFIG REQUIRED)
add_library(aksara_camera_accelerator SHARED bridge.cpp)
target_compile_features(aksara_camera_accelerator PRIVATE cxx_std_17)
# Android's toolchain disables exceptions by default. The JNI bridge catches
# native failures and translates them to Java exceptions; enable unwinding only here.
set_source_files_properties(bridge.cpp PROPERTIES COMPILE_OPTIONS "-fexceptions")
target_include_directories(aksara_camera_accelerator PRIVATE "${HALIDE_INCLUDE}" "${HALIDE_GENERATED}")
target_link_libraries(aksara_camera_accelerator PRIVATE ncnn "${HALIDE_GENERATED}/aksara_halide_detail.a" android log dl m)
target_link_options(aksara_camera_accelerator PRIVATE -Wl,-z,max-page-size=16384 -Wl,--no-undefined)
