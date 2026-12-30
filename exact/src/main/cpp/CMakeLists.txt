cmake_minimum_required(VERSION 3.22.1)
project(folio_lok CXX)

# Does not link to LibreOffice: every call goes through the table of functions behind the handle it gives.
add_library(folio_lok SHARED lok_bridge.cpp)
target_include_directories(folio_lok PRIVATE ${CMAKE_CURRENT_SOURCE_DIR})
target_compile_features(folio_lok PRIVATE cxx_std_20)
target_compile_options(folio_lok PRIVATE -Wall -Wextra -Werror -fno-exceptions -fno-rtti -fvisibility=hidden)
target_link_libraries(folio_lok log)
