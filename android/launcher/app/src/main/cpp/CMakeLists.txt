cmake_minimum_required(VERSION 3.22.1)
project(vivac_whisper C CXX)

# The engine is a submodule at the repository root, outside android/ so the privacy scan never reads upstream sources.
get_filename_component(REPO_DIR "${CMAKE_CURRENT_SOURCE_DIR}/../../../../../.." ABSOLUTE)
set(WHISPER_DIR "${REPO_DIR}/third_party/whisper.cpp")
if(NOT EXISTS "${WHISPER_DIR}/CMakeLists.txt")
    message(FATAL_ERROR
        "whisper.cpp is missing. From the repository root run:\n"
        "  git submodule update --init third_party/whisper.cpp")
endif()

# Source paths end up in assertion messages and in OpenMP's location records; keep this machine's out of the APK.
# The records ignore the prefix map but stay empty without debug info, which the APK does not carry anyway.
add_compile_options("-ffile-prefix-map=${REPO_DIR}=." -g0)

# FindOpenMP must take the static libomp.a, so no second library has to ship.
set(CMAKE_FIND_LIBRARY_SUFFIXES .a)

add_subdirectory("${WHISPER_DIR}" whisper EXCLUDE_FROM_ALL)

add_library(vivac_whisper SHARED vivac_whisper.cpp)
target_compile_features(vivac_whisper PRIVATE cxx_std_17)
target_link_libraries(vivac_whisper PRIVATE whisper)
