cmake_minimum_required(VERSION 3.22.1)
project("turbovpn_native" LANGUAGES C)

add_library(
    turbovpn_native
    SHARED
    native_tunnel_jni.c
)

find_library(log-lib log)

target_link_libraries(
    turbovpn_native
    ${log-lib}
)
