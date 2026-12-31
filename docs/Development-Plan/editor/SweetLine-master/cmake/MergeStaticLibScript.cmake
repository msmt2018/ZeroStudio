# Cross-platform script invoked via `cmake -P` to merge multiple static archives
# into a single output archive without relying on host shell globbing or `cd &&`.
#
# Required -D variables:
#   MERGE_MODE : MSVC_LIB | MSVC_LINK_LIB | APPLE_LIBTOOL | AR
#   TOOL       : Archiver executable path (lib.exe, link.exe, libtool, ar, llvm-ar, emar)
#   RANLIB     : Optional ranlib executable path (used in AR mode when available)
#   OUTPUT     : Destination archive file path
#   WORK_DIR   : Scratch directory (recreated and removed by this script)
# Positional arguments after `--`: input static library paths to merge.

if (NOT DEFINED MERGE_MODE OR "${MERGE_MODE}" STREQUAL "")
    message(FATAL_ERROR "MergeStaticLibScript: MERGE_MODE is required")
endif ()
if (NOT DEFINED TOOL OR "${TOOL}" STREQUAL "")
    message(FATAL_ERROR "MergeStaticLibScript: TOOL is required")
endif ()
if (NOT DEFINED OUTPUT OR "${OUTPUT}" STREQUAL "")
    message(FATAL_ERROR "MergeStaticLibScript: OUTPUT is required")
endif ()
if (NOT DEFINED WORK_DIR OR "${WORK_DIR}" STREQUAL "")
    message(FATAL_ERROR "MergeStaticLibScript: WORK_DIR is required")
endif ()

get_filename_component(OUTPUT "${OUTPUT}" ABSOLUTE)
get_filename_component(WORK_DIR "${WORK_DIR}" ABSOLUTE)

set(INPUT_LIBS)
set(_after_sep FALSE)
math(EXPR _last_arg_idx "${CMAKE_ARGC} - 1")
foreach (_i RANGE 0 ${_last_arg_idx})
    set(_arg "${CMAKE_ARGV${_i}}")
    if (_after_sep)
        if (NOT "${_arg}" STREQUAL "")
            get_filename_component(_abs_arg "${_arg}" ABSOLUTE)
            list(APPEND INPUT_LIBS "${_abs_arg}")
        endif ()
    elseif ("${_arg}" STREQUAL "--")
        set(_after_sep TRUE)
    endif ()
endforeach ()

list(LENGTH INPUT_LIBS _input_count)
if (_input_count LESS 2)
    message(FATAL_ERROR "MergeStaticLibScript: expected at least 2 input archives, got ${_input_count}")
endif ()

foreach (_lib IN LISTS INPUT_LIBS)
    if (NOT EXISTS "${_lib}")
        message(FATAL_ERROR "MergeStaticLibScript: input archive does not exist: ${_lib}")
    endif ()
endforeach ()

function(_sl_run_cmd desc work_dir)
    execute_process(
            COMMAND ${ARGN}
            WORKING_DIRECTORY "${work_dir}"
            RESULT_VARIABLE _rc
            OUTPUT_VARIABLE _stdout
            ERROR_VARIABLE _stderr
    )
    if (NOT _rc EQUAL 0)
        message(FATAL_ERROR
                "MergeStaticLibScript: ${desc} failed (exit code ${_rc})\n"
                "Command: ${ARGN}\n"
                "Stdout: ${_stdout}\n"
                "Stderr: ${_stderr}"
        )
    endif ()
endfunction()

# Start from a clean scratch directory so stale objects from previous builds are never picked up.
file(REMOVE_RECURSE "${WORK_DIR}")
file(MAKE_DIRECTORY "${WORK_DIR}")

get_filename_component(_output_name "${OUTPUT}" NAME)
set(_temp_output "${WORK_DIR}/${_output_name}")

if (MERGE_MODE STREQUAL "MSVC_LIB")
    _sl_run_cmd("merging MSVC static archives" "${WORK_DIR}"
            "${TOOL}" /NOLOGO "/OUT:${_temp_output}" ${INPUT_LIBS})
elseif (MERGE_MODE STREQUAL "MSVC_LINK_LIB")
    _sl_run_cmd("merging MSVC static archives via link /lib" "${WORK_DIR}"
            "${TOOL}" /LIB /NOLOGO "/OUT:${_temp_output}" ${INPUT_LIBS})
elseif (MERGE_MODE STREQUAL "APPLE_LIBTOOL")
    _sl_run_cmd("merging Apple static archives" "${WORK_DIR}"
            "${TOOL}" -static -o "${_temp_output}" ${INPUT_LIBS})
elseif (MERGE_MODE STREQUAL "AR")
    set(_all_objects)
    set(_idx 0)
    foreach (_lib IN LISTS INPUT_LIBS)
        set(_extract_dir "${WORK_DIR}/lib_${_idx}")
        file(MAKE_DIRECTORY "${_extract_dir}")
        _sl_run_cmd("extracting archive ${_lib}" "${_extract_dir}"
                "${TOOL}" x "${_lib}")

        file(GLOB _extracted LIST_DIRECTORIES false "${_extract_dir}/*")
        foreach (_obj IN LISTS _extracted)
            get_filename_component(_obj_name "${_obj}" NAME)
            # BSD/Apple `ar x` may extract symbol-table pseudo-members such as `__.SYMDEF SORTED`.
            if (NOT _obj_name MATCHES "^__\\.SYMDEF")
                list(APPEND _all_objects "${_obj}")
            endif ()
        endforeach ()
        math(EXPR _idx "${_idx} + 1")
    endforeach ()

    list(LENGTH _all_objects _obj_count)
    if (_obj_count EQUAL 0)
        message(FATAL_ERROR "MergeStaticLibScript: no object files were extracted from ${INPUT_LIBS}")
    endif ()

    # Append objects in bounded batches to stay safely below Windows command-line length limits,
    # using quick-append (`q`) so identical basenames from different input archives do not overwrite each other.
    set(_batch)
    set(_batch_size 0)
    set(_first_batch TRUE)
    foreach (_obj IN LISTS _all_objects)
        list(APPEND _batch "${_obj}")
        math(EXPR _batch_size "${_batch_size} + 1")
        if (_batch_size EQUAL 32)
            if (_first_batch)
                _sl_run_cmd("creating merged archive" "${WORK_DIR}"
                        "${TOOL}" qc "${_temp_output}" ${_batch})
                set(_first_batch FALSE)
            else ()
                _sl_run_cmd("appending objects to merged archive" "${WORK_DIR}"
                        "${TOOL}" q "${_temp_output}" ${_batch})
            endif ()
            set(_batch)
            set(_batch_size 0)
        endif ()
    endforeach ()

    if (_batch_size GREATER 0)
        if (_first_batch)
            _sl_run_cmd("creating merged archive" "${WORK_DIR}"
                    "${TOOL}" qc "${_temp_output}" ${_batch})
        else ()
            _sl_run_cmd("appending remaining objects to merged archive" "${WORK_DIR}"
                    "${TOOL}" q "${_temp_output}" ${_batch})
        endif ()
    endif ()

    # Build the archive symbol table via ranlib when available, otherwise `ar s`.
    if (DEFINED RANLIB AND NOT "${RANLIB}" STREQUAL "" AND NOT "${RANLIB}" STREQUAL ":" AND NOT "${RANLIB}" MATCHES "NOTFOUND$")
        _sl_run_cmd("indexing merged archive with ranlib" "${WORK_DIR}"
                "${RANLIB}" "${_temp_output}")
    else ()
        _sl_run_cmd("indexing merged archive with ar s" "${WORK_DIR}"
                "${TOOL}" s "${_temp_output}")
    endif ()
else ()
    message(FATAL_ERROR "MergeStaticLibScript: unsupported MERGE_MODE '${MERGE_MODE}'")
endif ()

_sl_run_cmd("installing merged archive to ${OUTPUT}" "${WORK_DIR}"
        "${CMAKE_COMMAND}" -E copy "${_temp_output}" "${OUTPUT}")

file(REMOVE_RECURSE "${WORK_DIR}")
