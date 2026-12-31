if (TARGET SweetLine3p::Oniguruma)
    return()
endif ()

set(_SWEETLINE_ONIG_DIR "${CMAKE_CURRENT_LIST_DIR}")
set(_SWEETLINE_ONIG_SRC_DIR "${_SWEETLINE_ONIG_DIR}/src")
set(_SWEETLINE_ONIG_INCLUDE_DIR "${_SWEETLINE_ONIG_DIR}/include")

add_library(sweetline_3p_oniguruma STATIC
        "${_SWEETLINE_ONIG_SRC_DIR}/regerror.c"
        "${_SWEETLINE_ONIG_SRC_DIR}/regparse.c"
        "${_SWEETLINE_ONIG_SRC_DIR}/regext.c"
        "${_SWEETLINE_ONIG_SRC_DIR}/regcomp.c"
        "${_SWEETLINE_ONIG_SRC_DIR}/regexec.c"
        "${_SWEETLINE_ONIG_SRC_DIR}/reggnu.c"
        "${_SWEETLINE_ONIG_SRC_DIR}/regenc.c"
        "${_SWEETLINE_ONIG_SRC_DIR}/regsyntax.c"
        "${_SWEETLINE_ONIG_SRC_DIR}/regtrav.c"
        "${_SWEETLINE_ONIG_SRC_DIR}/regversion.c"
        "${_SWEETLINE_ONIG_SRC_DIR}/st.c"
        "${_SWEETLINE_ONIG_SRC_DIR}/onig_init.c"
        "${_SWEETLINE_ONIG_SRC_DIR}/unicode.c"
        "${_SWEETLINE_ONIG_SRC_DIR}/ascii.c"
        "${_SWEETLINE_ONIG_SRC_DIR}/utf8.c"
        "${_SWEETLINE_ONIG_SRC_DIR}/utf16_be.c"
        "${_SWEETLINE_ONIG_SRC_DIR}/utf16_le.c"
        "${_SWEETLINE_ONIG_SRC_DIR}/utf32_be.c"
        "${_SWEETLINE_ONIG_SRC_DIR}/utf32_le.c"
        "${_SWEETLINE_ONIG_SRC_DIR}/euc_jp.c"
        "${_SWEETLINE_ONIG_SRC_DIR}/sjis.c"
        "${_SWEETLINE_ONIG_SRC_DIR}/iso8859_1.c"
        "${_SWEETLINE_ONIG_SRC_DIR}/iso8859_2.c"
        "${_SWEETLINE_ONIG_SRC_DIR}/iso8859_3.c"
        "${_SWEETLINE_ONIG_SRC_DIR}/iso8859_4.c"
        "${_SWEETLINE_ONIG_SRC_DIR}/iso8859_5.c"
        "${_SWEETLINE_ONIG_SRC_DIR}/iso8859_6.c"
        "${_SWEETLINE_ONIG_SRC_DIR}/iso8859_7.c"
        "${_SWEETLINE_ONIG_SRC_DIR}/iso8859_8.c"
        "${_SWEETLINE_ONIG_SRC_DIR}/iso8859_9.c"
        "${_SWEETLINE_ONIG_SRC_DIR}/iso8859_10.c"
        "${_SWEETLINE_ONIG_SRC_DIR}/iso8859_11.c"
        "${_SWEETLINE_ONIG_SRC_DIR}/iso8859_13.c"
        "${_SWEETLINE_ONIG_SRC_DIR}/iso8859_14.c"
        "${_SWEETLINE_ONIG_SRC_DIR}/iso8859_15.c"
        "${_SWEETLINE_ONIG_SRC_DIR}/iso8859_16.c"
        "${_SWEETLINE_ONIG_SRC_DIR}/euc_tw.c"
        "${_SWEETLINE_ONIG_SRC_DIR}/euc_kr.c"
        "${_SWEETLINE_ONIG_SRC_DIR}/big5.c"
        "${_SWEETLINE_ONIG_SRC_DIR}/gb18030.c"
        "${_SWEETLINE_ONIG_SRC_DIR}/koi8_r.c"
        "${_SWEETLINE_ONIG_SRC_DIR}/cp1251.c"
        "${_SWEETLINE_ONIG_SRC_DIR}/euc_jp_prop.c"
        "${_SWEETLINE_ONIG_SRC_DIR}/sjis_prop.c"
        "${_SWEETLINE_ONIG_SRC_DIR}/unicode_unfold_key.c"
        "${_SWEETLINE_ONIG_SRC_DIR}/unicode_fold1_key.c"
        "${_SWEETLINE_ONIG_SRC_DIR}/unicode_fold2_key.c"
        "${_SWEETLINE_ONIG_SRC_DIR}/unicode_fold3_key.c"
)

set_target_properties(sweetline_3p_oniguruma PROPERTIES
        POSITION_INDEPENDENT_CODE ON
        C_VISIBILITY_PRESET hidden
)

target_compile_definitions(sweetline_3p_oniguruma
        PUBLIC
        ONIG_STATIC=1
)

target_include_directories(sweetline_3p_oniguruma
        PUBLIC
        "$<BUILD_INTERFACE:${_SWEETLINE_ONIG_INCLUDE_DIR}/oniguruma>"
        PRIVATE
        "${_SWEETLINE_ONIG_SRC_DIR}"
)

if (MSVC)
    target_compile_definitions(sweetline_3p_oniguruma PRIVATE _CRT_SECURE_NO_WARNINGS)
    target_compile_options(sweetline_3p_oniguruma PRIVATE
            /utf-8
            /wd4018 /wd4100 /wd4127 /wd4244 /wd4267 /wd4305 /wd4311 /wd4312
            /wd4456 /wd4457 /wd4701 /wd4706
    )
elseif (CMAKE_C_COMPILER_ID MATCHES "GNU|Clang|AppleClang")
    target_compile_options(sweetline_3p_oniguruma PRIVATE -w)
endif ()

add_library(SweetLine3p::Oniguruma ALIAS sweetline_3p_oniguruma)
