import Darwin
#if os(iOS)
import SweetLineCoreIOS
#elseif os(macOS)
import SweetLineCoreMacOS
#endif

/// External line provider implemented by host editors for zero-copy incremental analysis.
public protocol LineSource {
    /// Returns the current total number of lines in the host document.
    func lineCount() -> UInt32

    /// Returns the content of zero-based `line` (excluding trailing `\r` and `\n`), or `nil` if out of range.
    func readLine(_ line: UInt32) -> String?
}

internal final class LineSourceBridge {
    private let source: any LineSource
    private var scratch: UnsafeMutablePointer<CChar>?
    private var scratchCapacity: Int = 0

    init(source: any LineSource) {
        self.source = source
    }

    deinit {
        scratch?.deallocate()
    }

    func makeNativeSource() -> sl_line_source_t {
        sl_line_source_t(
            user_data: Unmanaged.passUnretained(self).toOpaque(),
            line_count: { userData in
                guard let userData else { return 0 }
                let bridge = Unmanaged<LineSourceBridge>.fromOpaque(userData).takeUnretainedValue()
                return bridge.source.lineCount()
            },
            read_line: { userData, line, outPtr, outLen in
                guard let userData else { return false }
                let bridge = Unmanaged<LineSourceBridge>.fromOpaque(userData).takeUnretainedValue()
                return bridge.readLine(line, outPtr: outPtr, outLen: outLen)
            }
        )
    }

    private func readLine(
        _ line: UInt32,
        outPtr: UnsafeMutablePointer<UnsafePointer<CChar>?>?,
        outLen: UnsafeMutablePointer<Int>?
    ) -> Bool {
        guard var text = source.readLine(line) else {
            outPtr?.pointee = nil
            outLen?.pointee = 0
            return false
        }

        return text.withUTF8 { utf8Buffer in
            let byteCount = utf8Buffer.count
            guard byteCount > 0, let srcBase = utf8Buffer.baseAddress else {
                outPtr?.pointee = nil
                outLen?.pointee = 0
                return true
            }
            ensureScratchCapacity(byteCount)
            guard let dst = scratch else {
                outPtr?.pointee = nil
                outLen?.pointee = 0
                return false
            }
            memcpy(dst, srcBase, byteCount)
            outPtr?.pointee = UnsafePointer(dst)
            outLen?.pointee = byteCount
            return true
        }
    }

    private func ensureScratchCapacity(_ required: Int) {
        guard required > scratchCapacity else { return }
        let newCapacity = max(required, max(scratchCapacity * 2, 256))
        scratch?.deallocate()
        scratch = UnsafeMutablePointer<CChar>.allocate(capacity: newCapacity)
        scratchCapacity = newCapacity
    }
}
