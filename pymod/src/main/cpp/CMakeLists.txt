cmake_minimum_required(VERSION 3.22.1)
project(pymod C)

set(PY_LIBS ${CMAKE_CURRENT_SOURCE_DIR}/../jniLibs/${ANDROID_ABI})

# 头文件按 ABI 分开：pyconfig.h 里的 SIZEOF_VOID_P/SIZEOF_LONG 是 ABI 相关的。
if(ANDROID_ABI STREQUAL "arm64-v8a")
    set(PY_INCLUDE ${CMAKE_CURRENT_SOURCE_DIR}/include/arm64/python3.8)
else()
    set(PY_INCLUDE ${CMAKE_CURRENT_SOURCE_DIR}/include/armv7/python3.8)
endif()

# libpython3.8.so 由 Chaquopy 预编译产物提供，随 jniLibs 一起打进 APK。
add_library(python3.8 SHARED IMPORTED)
set_target_properties(python3.8 PROPERTIES IMPORTED_LOCATION ${PY_LIBS}/libpython3.8.so)

add_library(pymod SHARED pymod.c)
target_include_directories(pymod PRIVATE ${PY_INCLUDE})
target_link_libraries(pymod python3.8 android log)
