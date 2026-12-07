cmake_minimum_required(VERSION 3.22.1)
project(nightshell_discord LANGUAGES CXX)

add_library(nightshell_discord SHARED discord_presence.cpp)

target_compile_features(nightshell_discord PRIVATE cxx_std_17)
target_compile_definitions(nightshell_discord PRIVATE DISCORDPP_IMPLEMENTATION)

find_package(discord_partner_sdk REQUIRED CONFIG)

target_link_libraries(
    nightshell_discord
    PRIVATE
    discord_partner_sdk::discord_partner_sdk
    android
    log
)
