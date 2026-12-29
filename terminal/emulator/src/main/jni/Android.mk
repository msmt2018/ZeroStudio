LOCAL_PATH:= $(call my-dir)
include $(CLEAR_VARS)
LOCAL_MODULE:= libtermux
LOCAL_SRC_FILES:= termux.c process.cpp
LOCAL_CPPFLAGS += -std=c++17 -Wall -Wextra
include $(BUILD_SHARED_LIBRARY)
