cmake_minimum_required(VERSION 3.22.1)

project("dspcore")

add_library(
    dspcore
    SHARED
    dsp_core.cpp
    dsp_license.cpp
    dsp_native.cpp
)

find_library(
    log-lib
    log
)

target_link_libraries(
    dspcore
    ${log-lib}
)
