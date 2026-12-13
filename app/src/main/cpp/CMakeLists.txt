cmake_minimum_required(VERSION 3.22.1)
project("termuxlite_pty")

add_library(
    termuxlite_pty
    SHARED
    pty_helper.cpp
)

find_library(log-lib log)

target_link_libraries(
    termuxlite_pty
    ${log-lib}
)
