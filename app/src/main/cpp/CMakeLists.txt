cmake_minimum_required(VERSION 3.22.1)
project("dnambient" LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)

add_library(
    dnambient
    SHARED
    ambient_soundscape_dsp.cpp
    ambient_gl_engine.cpp
    ambient_jni.cpp
)

target_compile_options(
    dnambient
    PRIVATE
    -O3
    -ffast-math
    -fvisibility=hidden
    -Wall
    -Wno-unused-parameter
)

find_library(log-lib log)
find_library(gles3-lib GLESv3)
find_library(egl-lib EGL)

target_link_libraries(
    dnambient
    ${gles3-lib}
    ${egl-lib}
    ${log-lib}
    m
)
