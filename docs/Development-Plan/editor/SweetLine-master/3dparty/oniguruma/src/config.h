#ifndef ONIG_CONFIG_H
#define ONIG_CONFIG_H

/* Portable Oniguruma 6.9.10 configuration for all SweetLine target platforms
   (Windows MSVC/MinGW, Linux, macOS, iOS, Android, OHOS, Emscripten). */

#define PACKAGE "onig"
#define PACKAGE_VERSION "6.9.10"
#define VERSION "6.9.10"
#define USE_CRNL_AS_LINE_TERMINATOR 0

#define HAVE_STDINT_H 1
#define HAVE_INTTYPES_H 1
#define HAVE_SYS_TYPES_H 1
#define HAVE_TIME_H 1

#if defined(_WIN32)
#  define HAVE_ALLOCA 1
#  define SIZEOF_INT 4
#  define SIZEOF_LONG 4
#  define SIZEOF_LONG_LONG 8
#  if defined(_WIN64)
#    define SIZEOF_VOIDP 8
#    define SIZEOF_INTPTR_T 8
#  else
#    define SIZEOF_VOIDP 4
#    define SIZEOF_INTPTR_T 4
#  endif
#  if defined(_USE_32BIT_TIME_T)
#    define SIZEOF_TIME_T 4
#  else
#    define SIZEOF_TIME_T 8
#  endif
#else
#  if defined(__has_include)
#    if __has_include(<alloca.h>)
#      define HAVE_ALLOCA_H 1
#    endif
#    if __has_include(<unistd.h>)
#      define HAVE_UNISTD_H 1
#    endif
#    if __has_include(<sys/time.h>)
#      define HAVE_SYS_TIME_H 1
#    endif
#    if __has_include(<sys/times.h>)
#      define HAVE_SYS_TIMES_H 1
#    endif
#  else
#    define HAVE_ALLOCA_H 1
#    define HAVE_UNISTD_H 1
#    define HAVE_SYS_TIME_H 1
#    define HAVE_SYS_TIMES_H 1
#  endif
#  define HAVE_ALLOCA 1
#  define HAVE_CLOCK_GETTIME 1
#  if defined(__SIZEOF_INT__)
#    define SIZEOF_INT __SIZEOF_INT__
#  else
#    define SIZEOF_INT 4
#  endif
#  if defined(__SIZEOF_LONG__)
#    define SIZEOF_LONG __SIZEOF_LONG__
#  elif defined(__LP64__)
#    define SIZEOF_LONG 8
#  else
#    define SIZEOF_LONG 4
#  endif
#  if defined(__SIZEOF_LONG_LONG__)
#    define SIZEOF_LONG_LONG __SIZEOF_LONG_LONG__
#  else
#    define SIZEOF_LONG_LONG 8
#  endif
#  if defined(__SIZEOF_POINTER__)
#    define SIZEOF_VOIDP __SIZEOF_POINTER__
#    define SIZEOF_INTPTR_T __SIZEOF_POINTER__
#  elif defined(__LP64__) || defined(__x86_64__) || defined(__aarch64__) || defined(__arm64__)
#    define SIZEOF_VOIDP 8
#    define SIZEOF_INTPTR_T 8
#  else
#    define SIZEOF_VOIDP 4
#    define SIZEOF_INTPTR_T 4
#  endif
#  define SIZEOF_TIME_T SIZEOF_LONG
#endif

#endif /* ONIG_CONFIG_H */
