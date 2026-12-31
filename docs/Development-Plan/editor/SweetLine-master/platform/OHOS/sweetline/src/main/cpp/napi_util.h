#ifndef SWEETLINE_NAPI_UTIL_H
#define SWEETLINE_NAPI_UTIL_H

#include <cstdint>
#include <memory>
#include <string>
#include <string_view>
#include "napi/native_api.h"
#include "sweetline/sweetline.h"

namespace sweetline_napi {

  /// RAII guard for opening and closing a local N-API handle scope.
  class NapiHandleScope {
  public:
    explicit NapiHandleScope(napi_env env) : m_env_(env) {
      if (m_env_ != nullptr && napi_open_handle_scope(m_env_, &m_scope_) == napi_ok) {
        m_open_ = true;
      }
    }

    ~NapiHandleScope() {
      if (m_open_) {
        napi_close_handle_scope(m_env_, m_scope_);
      }
    }

    NapiHandleScope(const NapiHandleScope&) = delete;
    NapiHandleScope& operator=(const NapiHandleScope&) = delete;

  private:
    napi_env m_env_ {nullptr};
    napi_handle_scope m_scope_ {nullptr};
    bool m_open_ {false};
  };

  /// Type-tagged native wrapper stored inside JS objects via napi_wrap.
  template <typename T>
  struct NativeWrapper {
    uint64_t magic {0};
    NS_SWEETLINE::SharedPtr<T> ptr;
  };

  /// Stack-allocated argument passed through napi_external for internal C++ construction.
  template <typename T>
  struct InternalWrapArg {
    uint64_t magic {0};
    NS_SWEETLINE::SharedPtr<T> ptr;
  };

  template <typename T>
  inline void finalizeNativeWrapper(napi_env, void* data, void*) {
    delete static_cast<NativeWrapper<T>*>(data);
  }

  template <typename T>
  inline NativeWrapper<T>* unwrapNativeWrapper(napi_env env, napi_value obj, uint64_t expected_magic) {
    if (env == nullptr || obj == nullptr) {
      return nullptr;
    }
    napi_valuetype type = napi_undefined;
    if (napi_typeof(env, obj, &type) != napi_ok || type != napi_object) {
      return nullptr;
    }
    void* raw = nullptr;
    if (napi_unwrap(env, obj, &raw) != napi_ok || raw == nullptr) {
      return nullptr;
    }
    auto* wrapper = static_cast<NativeWrapper<T>*>(raw);
    if (wrapper->magic != expected_magic) {
      return nullptr;
    }
    return wrapper;
  }

  template <typename T>
  inline NS_SWEETLINE::SharedPtr<T> unwrapNative(napi_env env, napi_value obj, uint64_t expected_magic) {
    NativeWrapper<T>* wrapper = unwrapNativeWrapper<T>(env, obj, expected_magic);
    return wrapper != nullptr ? wrapper->ptr : nullptr;
  }

  inline napi_value getNapiUndefined(napi_env env) {
    napi_value result = nullptr;
    napi_get_undefined(env, &result);
    return result;
  }

  inline napi_value getNapiNull(napi_env env) {
    napi_value result = nullptr;
    napi_get_null(env, &result);
    return result;
  }

  inline napi_value createNapiBool(napi_env env, bool value) {
    napi_value result = nullptr;
    napi_get_boolean(env, value, &result);
    return result;
  }

  inline napi_value createNapiInt32(napi_env env, int32_t value) {
    napi_value result = nullptr;
    napi_create_int32(env, value, &result);
    return result;
  }

  inline napi_value createNapiUint32(napi_env env, uint32_t value) {
    napi_value result = nullptr;
    napi_create_uint32(env, value, &result);
    return result;
  }

  inline napi_value createNapiString(napi_env env, std::string_view str) {
    napi_value result = nullptr;
    napi_create_string_utf8(env, str.data() != nullptr ? str.data() : "", str.size(), &result);
    return result;
  }

  inline bool isNullOrUndefined(napi_env env, napi_value value) {
    if (env == nullptr || value == nullptr) {
      return true;
    }
    napi_valuetype type = napi_undefined;
    if (napi_typeof(env, value, &type) != napi_ok) {
      return true;
    }
    return type == napi_undefined || type == napi_null;
  }

  inline bool getNapiString(napi_env env, napi_value value, std::string& out) {
    out.clear();
    if (env == nullptr || value == nullptr) {
      return false;
    }
    napi_valuetype type = napi_undefined;
    if (napi_typeof(env, value, &type) != napi_ok || type != napi_string) {
      return false;
    }
    size_t len = 0;
    if (napi_get_value_string_utf8(env, value, nullptr, 0, &len) != napi_ok) {
      return false;
    }
    if (len == 0) {
      return true;
    }
    out.resize(len + 1);
    size_t copied = 0;
    if (napi_get_value_string_utf8(env, value, out.data(), len + 1, &copied) != napi_ok) {
      out.clear();
      return false;
    }
    out.resize(copied);
    return true;
  }

  inline int32_t getNapiInt32(napi_env env, napi_value value, int32_t default_val = 0) {
    if (isNullOrUndefined(env, value)) {
      return default_val;
    }
    int32_t out = default_val;
    if (napi_get_value_int32(env, value, &out) != napi_ok) {
      return default_val;
    }
    return out;
  }

  inline uint32_t getNapiClampedUint32(napi_env env, napi_value value, uint32_t default_val = 0) {
    if (isNullOrUndefined(env, value)) {
      return default_val;
    }
    int64_t raw = 0;
    if (napi_get_value_int64(env, value, &raw) != napi_ok) {
      return default_val;
    }
    if (raw <= 0) {
      return 0;
    }
    if (raw > static_cast<int64_t>(UINT32_MAX)) {
      return UINT32_MAX;
    }
    return static_cast<uint32_t>(raw);
  }

  inline uint64_t getNapiClampedUint64(napi_env env, napi_value value, uint64_t default_val = 0) {
    if (isNullOrUndefined(env, value)) {
      return default_val;
    }
    int64_t raw = 0;
    if (napi_get_value_int64(env, value, &raw) != napi_ok) {
      return default_val;
    }
    return raw <= 0 ? 0 : static_cast<uint64_t>(raw);
  }

  inline bool getNapiBool(napi_env env, napi_value value, bool default_val = false) {
    if (isNullOrUndefined(env, value)) {
      return default_val;
    }
    bool out = default_val;
    if (napi_get_value_bool(env, value, &out) != napi_ok) {
      return default_val;
    }
    return out;
  }

  inline bool getNamedPropIfPresent(napi_env env, napi_value obj, const char* key, napi_value* out) {
    if (isNullOrUndefined(env, obj) || key == nullptr || out == nullptr) {
      return false;
    }
    bool has_prop = false;
    if (napi_has_named_property(env, obj, key, &has_prop) != napi_ok || !has_prop) {
      return false;
    }
    if (napi_get_named_property(env, obj, key, out) != napi_ok || isNullOrUndefined(env, *out)) {
      return false;
    }
    return true;
  }

  inline int32_t getNamedInt32(napi_env env, napi_value obj, const char* key, int32_t default_val) {
    napi_value prop = nullptr;
    if (!getNamedPropIfPresent(env, obj, key, &prop)) {
      return default_val;
    }
    return getNapiInt32(env, prop, default_val);
  }

  inline uint32_t getNamedUint32(napi_env env, napi_value obj, const char* key, uint32_t default_val) {
    napi_value prop = nullptr;
    if (!getNamedPropIfPresent(env, obj, key, &prop)) {
      return default_val;
    }
    return getNapiClampedUint32(env, prop, default_val);
  }

  inline uint64_t getNamedUint64(napi_env env, napi_value obj, const char* key, uint64_t default_val) {
    napi_value prop = nullptr;
    if (!getNamedPropIfPresent(env, obj, key, &prop)) {
      return default_val;
    }
    return getNapiClampedUint64(env, prop, default_val);
  }

  inline bool getNamedBool(napi_env env, napi_value obj, const char* key, bool default_val) {
    napi_value prop = nullptr;
    if (!getNamedPropIfPresent(env, obj, key, &prop)) {
      return default_val;
    }
    return getNapiBool(env, prop, default_val);
  }

  /// Allocate a JS Int32Array backed by an engine-managed ArrayBuffer and return its writable pointer.
  inline bool createInt32TypedArray(napi_env env, size_t count, int32_t** out_data, napi_value* out_array) {
    void* raw_data = nullptr;
    napi_value array_buffer = nullptr;
    const size_t byte_length = count * sizeof(int32_t);
    if (napi_create_arraybuffer(env, byte_length, &raw_data, &array_buffer) != napi_ok) {
      napi_throw_error(env, nullptr, "Failed to allocate ArrayBuffer");
      return false;
    }
    if (napi_create_typedarray(env, napi_int32_array, count, array_buffer, 0, out_array) != napi_ok) {
      napi_throw_error(env, nullptr, "Failed to create Int32Array");
      return false;
    }
    if (out_data != nullptr) {
      *out_data = static_cast<int32_t*>(raw_data);
    }
    return true;
  }

} // namespace sweetline_napi

#endif // SWEETLINE_NAPI_UTIL_H
