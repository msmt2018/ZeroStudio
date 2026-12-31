set(_SWEETLINE_MERGE_STATIC_LIB_SCRIPT "${CMAKE_CURRENT_LIST_DIR}/MergeStaticLibScript.cmake")

function(merge_static_libs target)
    set(LIB_FILES)
    foreach (lib ${ARGN})
        if (TARGET ${lib})
            get_target_property(aliased_target ${lib} ALIASED_TARGET)
            if (aliased_target)
                set(lib_target ${aliased_target})
            else ()
                set(lib_target ${lib})
            endif ()
            get_target_property(lib_type ${lib_target} TYPE)
            if (lib_type STREQUAL "STATIC_LIBRARY")
                list(APPEND LIB_FILES "$<TARGET_FILE:${lib_target}>")
            endif ()
        else ()
            list(APPEND LIB_FILES "${lib}")
        endif ()
    endforeach ()

    if (NOT LIB_FILES)
        return()
    endif ()

    set(_merge_mode "")
    set(_merge_tool "")
    set(_merge_ranlib "")

    if (MSVC)
        if (CMAKE_AR)
            set(_merge_mode "MSVC_LIB")
            set(_merge_tool "${CMAKE_AR}")
        elseif (CMAKE_LINKER)
            set(_merge_mode "MSVC_LINK_LIB")
            set(_merge_tool "${CMAKE_LINKER}")
        else ()
            set(_merge_mode "MSVC_LINK_LIB")
            set(_merge_tool "link")
        endif ()
    elseif (APPLE)
        find_program(_sweetline_apple_libtool NAMES libtool PATHS /usr/bin NO_DEFAULT_PATH)
        if (_sweetline_apple_libtool)
            set(_merge_mode "APPLE_LIBTOOL")
            set(_merge_tool "${_sweetline_apple_libtool}")
        else ()
            set(_merge_mode "AR")
            set(_merge_tool "${CMAKE_AR}")
            set(_merge_ranlib "${CMAKE_RANLIB}")
        endif ()
    else ()
        set(_merge_mode "AR")
        set(_merge_tool "${CMAKE_AR}")
        set(_merge_ranlib "${CMAKE_RANLIB}")
    endif ()

    if (NOT _merge_tool)
        message(FATAL_ERROR "merge_static_libs: archiver tool not found for target ${target}")
    endif ()

    set(_merge_work_dir "${CMAKE_CURRENT_BINARY_DIR}/_merge_static/${target}/$<IF:$<BOOL:$<CONFIG>>,$<CONFIG>,default>")

    add_custom_command(TARGET ${target} POST_BUILD
            COMMAND "${CMAKE_COMMAND}"
            "-DMERGE_MODE=${_merge_mode}"
            "-DTOOL=${_merge_tool}"
            "-DRANLIB=${_merge_ranlib}"
            "-DOUTPUT=$<TARGET_FILE:${target}>"
            "-DWORK_DIR=${_merge_work_dir}"
            -P "${_SWEETLINE_MERGE_STATIC_LIB_SCRIPT}"
            --
            "$<TARGET_FILE:${target}>"
            ${LIB_FILES}
            COMMENT "Merging static libraries into ${target}"
            VERBATIM
    )
endfunction()
