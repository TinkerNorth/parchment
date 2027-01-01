cmake_minimum_required(VERSION 3.22.1)
project(parchment_adpf LANGUAGES C)

add_library(parchment_adpf SHARED parchment_adpf.c)

target_compile_options(
    parchment_adpf
    PRIVATE
        -std=c11
        -Wall
        -Wextra
        -Wpedantic
        -Wconversion
        -Wshadow
        -Werror
        -fvisibility=hidden
        -fstack-protector-strong
        $<$<OR:$<CONFIG:Release>,$<CONFIG:RelWithDebInfo>>:-U_FORTIFY_SOURCE>
        $<$<OR:$<CONFIG:Release>,$<CONFIG:RelWithDebInfo>>:-D_FORTIFY_SOURCE=2>
        -ffunction-sections
        -fdata-sections
        "-ffile-prefix-map=${CMAKE_CURRENT_SOURCE_DIR}=."
        "-ffile-prefix-map=${CMAKE_CURRENT_BINARY_DIR}=."
)
if(ANDROID_ABI STREQUAL "arm64-v8a")
    target_compile_options(parchment_adpf PRIVATE -mbranch-protection=standard)
endif()

target_link_options(
    parchment_adpf
    PRIVATE
        -Wl,--gc-sections
        -Wl,--as-needed
        -Wl,-z,relro
        -Wl,-z,now
        -Wl,-z,noexecstack
        -Wl,--build-id=none
)
if(ANDROID_ABI STREQUAL "arm64-v8a" OR ANDROID_ABI STREQUAL "x86_64")
    target_link_options(parchment_adpf PRIVATE -Wl,-z,max-page-size=16384)
endif()

target_link_libraries(parchment_adpf PRIVATE dl)
