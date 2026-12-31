using System.Reflection;
using System.Runtime.InteropServices;
using System.Text;

namespace SweetLine;

/// <summary>
/// P/Invoke binding layer for the SweetLine C API (<c>c_sweetline.h</c>).
/// </summary>
internal static class SweetLineNative {
	private const string NativeLibraryName = "sweetline";

	internal const int Ok = 0;
	internal const int ErrInvalidHandle = 1;
	internal const int ErrInvalidArg = 2;
	internal const int ErrSyntaxNotFound = 3;
	internal const int ErrBufferTooSmall = 4;

	internal const ushort StyleBold = 1;
	internal const ushort StyleItalic = 2;
	internal const ushort StyleStrikethrough = 4;

	internal const byte LineFlagTruncated = 1;

	[StructLayout(LayoutKind.Sequential)]
	internal struct SlErrorInfo {
		internal int Code;
		[MarshalAs(UnmanagedType.ByValArray, SizeConst = 256)]
		internal byte[]? Message;
	}

	[StructLayout(LayoutKind.Sequential)]
	internal struct SlStyle {
		internal int Foreground;
		internal int Background;
		internal ushort Flags;
		internal ushort Reserved;
	}

	[StructLayout(LayoutKind.Sequential)]
	internal struct SlToken {
		internal uint Start;
		internal uint Length;
		internal ushort StyleId;
		internal ushort Flags;
	}

	[StructLayout(LayoutKind.Sequential)]
	internal struct SlLineEntry {
		internal uint TokenOffset;
		internal uint TokenCount;
		internal uint EndState;
		internal byte Flags;
		internal byte Pad0;
		internal byte Pad1;
		internal byte Pad2;
	}

	[UnmanagedFunctionPointer(CallingConvention.Cdecl)]
	internal delegate uint SlLineCountCallback(IntPtr userData);

	[UnmanagedFunctionPointer(CallingConvention.Cdecl)]
	[return: MarshalAs(UnmanagedType.I1)]
	internal delegate bool SlReadLineCallback(IntPtr userData, uint line, out IntPtr outPtr, out nuint outLen);

	[StructLayout(LayoutKind.Sequential)]
	internal struct SlLineSource {
		internal IntPtr UserData;
		internal IntPtr LineCount;
		internal IntPtr ReadLine;
	}

	[StructLayout(LayoutKind.Sequential)]
	internal struct SlLineEdit {
		internal uint StartLine;
		internal uint OldEndLine;
		internal uint NewEndLine;
	}

	[StructLayout(LayoutKind.Sequential)]
	internal struct SlRange {
		internal uint StartLine;
		internal uint StartCol;
		internal uint EndLine;
		internal uint EndCol;
	}

	[StructLayout(LayoutKind.Sequential)]
	internal struct SlBudget {
		internal uint MaxLines;
		internal uint MaxBytes;
		internal ulong MaxMicroseconds;
		internal IntPtr CancelFlag;
	}

	[StructLayout(LayoutKind.Sequential)]
	internal struct SlAnalyzerConfig {
		internal int TabSize;
		internal uint MaxLineBytes;
		internal ulong RegexRetryLimit;
		internal uint ApproximateLookback;
		[MarshalAs(UnmanagedType.I1)]
		internal bool EnableIndentGuides;
		[MarshalAs(UnmanagedType.I1)]
		internal bool EnableBracketPairs;
	}

	[StructLayout(LayoutKind.Sequential)]
	internal struct SlEditResult {
		[MarshalAs(UnmanagedType.I1)]
		internal bool Converged;
		internal uint DirtyStartLine;
		internal uint DirtyLineCount;
		internal uint ExactFrontierLine;
	}

	[StructLayout(LayoutKind.Sequential)]
	internal struct SlAdvanceResult {
		internal AdvanceStatus Status;
		internal uint ExactFrontierLine;
		internal uint ProcessedLines;
		[MarshalAs(UnmanagedType.I1)]
		internal bool HasStateChange;
		internal uint ChangedStartLine;
		internal uint ChangedLineCount;
	}

	[StructLayout(LayoutKind.Sequential)]
	internal struct SlHighlightOptions {
		internal ColumnUnit ColumnUnit;
		internal HighlightMode Mode;
		internal SlBudget Budget;
	}

	[StructLayout(LayoutKind.Sequential)]
	internal struct SlHighlightOut {
		internal IntPtr Lines;
		internal uint LinesCapacity;
		internal uint LinesCount;
		internal IntPtr Tokens;
		internal uint TokensCapacity;
		internal uint TokensCount;
		internal uint StartLine;
		internal uint TotalLineCount;
		internal uint ExactFrontierLine;
		internal AdvanceStatus Status;
		[MarshalAs(UnmanagedType.I1)]
		internal bool IsApproximate;
	}

	[StructLayout(LayoutKind.Sequential)]
	internal struct SlIntBuffer {
		internal IntPtr Data;
		internal uint Capacity;
		internal uint Length;
	}

	[StructLayout(LayoutKind.Sequential)]
	internal struct SlBracketMatch {
		internal uint SelfLine;
		internal uint SelfCol;
		internal uint SelfLen;
		internal uint PartnerLine;
		internal uint PartnerCol;
		internal uint PartnerLen;
	}

	static SweetLineNative() {
		if (OperatingSystem.IsAndroid()) {
			return;
		}

		try {
			NativeLibrary.SetDllImportResolver(typeof(SweetLineNative).Assembly, ResolveLibrary);
		} catch (InvalidOperationException) {
			// Resolver might already be registered by host application.
		}
	}

	internal static void Initialize() {
	}

	internal static void ThrowIfError(int errorCode, string action) {
		if (errorCode == Ok) {
			return;
		}

		throw new InvalidOperationException($"Failed to {action}. Native error code: {errorCode}.");
	}

	internal static void ThrowIfCompileError(int errorCode, in SlErrorInfo errorInfo) {
		if (errorCode == Ok) {
			return;
		}

		string message = DecodeErrorMessage(errorInfo.Message);
		int code = errorInfo.Code != Ok ? errorInfo.Code : errorCode;
		throw new SyntaxCompileError(code, message);
	}

	internal static string DecodeErrorMessage(byte[]? messageBytes) {
		if (messageBytes is null || messageBytes.Length == 0) {
			return string.Empty;
		}

		int terminator = Array.IndexOf<byte>(messageBytes, 0);
		int length = terminator >= 0 ? terminator : messageBytes.Length;
		return length == 0 ? string.Empty : Encoding.UTF8.GetString(messageBytes, 0, length);
	}

	private static IntPtr ResolveLibrary(string libraryName, Assembly assembly, DllImportSearchPath? searchPath) {
		if (!string.Equals(libraryName, NativeLibraryName, StringComparison.OrdinalIgnoreCase)) {
			return IntPtr.Zero;
		}

		if (OperatingSystem.IsIOS()) {
			return NativeLibrary.GetMainProgramHandle();
		}

		foreach (string candidate in EnumerateLibraryCandidates()) {
			if (!File.Exists(candidate)) {
				continue;
			}

			if (NativeLibrary.TryLoad(candidate, out IntPtr handle)) {
				return handle;
			}
		}

		if (NativeLibrary.TryLoad(libraryName, assembly, searchPath, out IntPtr fallbackHandle)) {
			return fallbackHandle;
		}

		throw new DllNotFoundException(
			"Cannot load native library 'sweetline'. Set SWEETLINE_LIB_PATH to a directory/file containing " +
			"the library, or place the native library next to the application.");
	}

	private static IEnumerable<string> EnumerateLibraryCandidates() {
		string fileName = GetNativeLibraryFileName();
		List<string> list = [];
		HashSet<string> seen = new(StringComparer.OrdinalIgnoreCase);

		string? explicitPath = Environment.GetEnvironmentVariable("SWEETLINE_LIB_PATH");
		if (!string.IsNullOrWhiteSpace(explicitPath)) {
			if (File.Exists(explicitPath)) {
				TryAddCandidate(seen, list, explicitPath);
			} else {
				TryAddCandidate(seen, list, Path.Combine(explicitPath, fileName));
			}
		}

		string? loaderEnvVar = RuntimeInformation.IsOSPlatform(OSPlatform.OSX)
			? "DYLD_LIBRARY_PATH"
			: RuntimeInformation.IsOSPlatform(OSPlatform.Linux) ? "LD_LIBRARY_PATH" : null;
		if (loaderEnvVar is not null) {
			string? envPaths = Environment.GetEnvironmentVariable(loaderEnvVar);
			if (!string.IsNullOrWhiteSpace(envPaths)) {
				foreach (string dir in envPaths.Split(Path.PathSeparator, StringSplitOptions.RemoveEmptyEntries)) {
					TryAddCandidate(seen, list, Path.Combine(dir, fileName));
				}
			}
		}

		List<string> roots = [];
		if (!string.IsNullOrWhiteSpace(AppContext.BaseDirectory)) {
			roots.Add(AppContext.BaseDirectory);
		}

		try {
			string cwd = Directory.GetCurrentDirectory();
			if (!string.IsNullOrWhiteSpace(cwd)) {
				roots.Add(cwd);
			}
		} catch {
			// Ignore if current directory cannot be read.
		}

		string? currentRid = GetCurrentRuntimeIdentifier();
		foreach (string root in roots) {
			TryAddCandidate(seen, list, Path.Combine(root, fileName));
			if (currentRid is not null) {
				TryAddCandidate(seen, list, Path.Combine(root, "runtimes", currentRid, "native", fileName));
			}
			TryAddCandidate(seen, list, Path.Combine(root, "runtimes", "win-x64", "native", fileName));
			TryAddCandidate(seen, list, Path.Combine(root, "runtimes", "win-arm64", "native", fileName));
			TryAddCandidate(seen, list, Path.Combine(root, "runtimes", "linux-x64", "native", fileName));
			TryAddCandidate(seen, list, Path.Combine(root, "runtimes", "linux-arm64", "native", fileName));
			TryAddCandidate(seen, list, Path.Combine(root, "runtimes", "osx-arm64", "native", fileName));
			TryAddCandidate(seen, list, Path.Combine(root, "runtimes", "osx-x64", "native", fileName));
		}

		return list;
	}

	private static string? GetCurrentRuntimeIdentifier() {
		string? os = RuntimeInformation.IsOSPlatform(OSPlatform.Windows) ? "win"
			: RuntimeInformation.IsOSPlatform(OSPlatform.OSX) ? "osx"
			: RuntimeInformation.IsOSPlatform(OSPlatform.Linux) ? "linux"
			: null;
		string? arch = RuntimeInformation.ProcessArchitecture switch {
			Architecture.X64 => "x64",
			Architecture.Arm64 => "arm64",
			_ => null
		};
		return os is not null && arch is not null ? $"{os}-{arch}" : null;
	}

	private static void TryAddCandidate(HashSet<string> seen, List<string> list, string? path) {
		if (string.IsNullOrWhiteSpace(path)) {
			return;
		}

		try {
			string normalized = Path.GetFullPath(path);
			if (seen.Add(normalized)) {
				list.Add(normalized);
			}
		} catch {
			// Ignore invalid paths.
		}
	}

	private static string GetNativeLibraryFileName() {
		if (RuntimeInformation.IsOSPlatform(OSPlatform.Windows)) {
			return "sweetline.dll";
		}

		if (RuntimeInformation.IsOSPlatform(OSPlatform.OSX)) {
			return "libsweetline.dylib";
		}

		return "libsweetline.so";
	}

	[DllImport(NativeLibraryName, EntryPoint = "sl_engine_create", CallingConvention = CallingConvention.Cdecl)]
	internal static extern IntPtr EngineCreate();

	[DllImport(NativeLibraryName, EntryPoint = "sl_engine_destroy", CallingConvention = CallingConvention.Cdecl)]
	internal static extern void EngineDestroy(IntPtr engine);

	[DllImport(NativeLibraryName, EntryPoint = "sl_engine_define_macro", CallingConvention = CallingConvention.Cdecl)]
	internal static extern int EngineDefineMacro(IntPtr engine, [MarshalAs(UnmanagedType.LPUTF8Str)] string name);

	[DllImport(NativeLibraryName, EntryPoint = "sl_engine_undefine_macro", CallingConvention = CallingConvention.Cdecl)]
	internal static extern int EngineUndefineMacro(IntPtr engine, [MarshalAs(UnmanagedType.LPUTF8Str)] string name);

	[DllImport(NativeLibraryName, EntryPoint = "sl_engine_register_style", CallingConvention = CallingConvention.Cdecl)]
	internal static extern int EngineRegisterStyle(IntPtr engine, [MarshalAs(UnmanagedType.LPUTF8Str)] string name, int styleId);

	[DllImport(NativeLibraryName, EntryPoint = "sl_engine_style_name", CallingConvention = CallingConvention.Cdecl)]
	internal static extern IntPtr EngineStyleName(IntPtr engine, int styleId);

	[DllImport(NativeLibraryName, EntryPoint = "sl_engine_compile_json", CallingConvention = CallingConvention.Cdecl)]
	internal static extern int EngineCompileJson(IntPtr engine, [MarshalAs(UnmanagedType.LPUTF8Str)] string json,
		[MarshalAs(UnmanagedType.I1)] bool inlineStyle, out SlErrorInfo outError);

	[DllImport(NativeLibraryName, EntryPoint = "sl_engine_compile_file", CallingConvention = CallingConvention.Cdecl)]
	internal static extern int EngineCompileFile(IntPtr engine, [MarshalAs(UnmanagedType.LPUTF8Str)] string path,
		[MarshalAs(UnmanagedType.I1)] bool inlineStyle, out SlErrorInfo outError);

	[DllImport(NativeLibraryName, EntryPoint = "sl_engine_get_palette", CallingConvention = CallingConvention.Cdecl)]
	internal static extern int EngineGetPalette(IntPtr engine, [MarshalAs(UnmanagedType.LPUTF8Str)] string syntaxName,
		[Out] SlStyle[]? outStyles, uint capacity, out uint outCount, [MarshalAs(UnmanagedType.I1)] out bool outHasInline);

	[DllImport(NativeLibraryName, EntryPoint = "sl_engine_highlight_text", CallingConvention = CallingConvention.Cdecl)]
	internal static extern int EngineHighlightText(IntPtr engine, [MarshalAs(UnmanagedType.LPUTF8Str)] string syntaxOrFile,
		[In] byte[]? text, nuint textLen, ColumnUnit columnUnit, ref SlHighlightOut outHighlight);

	[DllImport(NativeLibraryName, EntryPoint = "sl_engine_analyze_line", CallingConvention = CallingConvention.Cdecl)]
	internal static extern int EngineAnalyzeLine(IntPtr engine, [MarshalAs(UnmanagedType.LPUTF8Str)] string syntaxOrFile,
		[In] byte[]? lineText, nuint lineLen, uint startState, ColumnUnit columnUnit, [Out] SlToken[]? outTokens,
		uint tokensCapacity, out uint outTokensCount, out uint outEndState, [MarshalAs(UnmanagedType.I1)] out bool outTruncated);

	[DllImport(NativeLibraryName, EntryPoint = "sl_engine_analyze_indent_guides", CallingConvention = CallingConvention.Cdecl)]
	internal static extern int EngineAnalyzeIndentGuides(IntPtr engine, [MarshalAs(UnmanagedType.LPUTF8Str)] string syntaxOrFile,
		[In] byte[]? text, nuint textLen, int tabSize, ref SlIntBuffer outBuf);

	[DllImport(NativeLibraryName, EntryPoint = "sl_engine_analyze_bracket_pairs", CallingConvention = CallingConvention.Cdecl)]
	internal static extern int EngineAnalyzeBracketPairs(IntPtr engine, [MarshalAs(UnmanagedType.LPUTF8Str)] string syntaxOrFile,
		[In] byte[]? text, nuint textLen, ColumnUnit columnUnit, ref SlIntBuffer outBuf);

	[DllImport(NativeLibraryName, EntryPoint = "sl_analyzer_create", CallingConvention = CallingConvention.Cdecl)]
	internal static extern IntPtr AnalyzerCreate(IntPtr engine, [MarshalAs(UnmanagedType.LPUTF8Str)] string fileName,
		in SlLineSource source, in SlAnalyzerConfig config);

	[DllImport(NativeLibraryName, EntryPoint = "sl_analyzer_create", CallingConvention = CallingConvention.Cdecl)]
	internal static extern IntPtr AnalyzerCreate(IntPtr engine, [MarshalAs(UnmanagedType.LPUTF8Str)] string fileName,
		in SlLineSource source, IntPtr config);

	[DllImport(NativeLibraryName, EntryPoint = "sl_analyzer_create_by_syntax", CallingConvention = CallingConvention.Cdecl)]
	internal static extern IntPtr AnalyzerCreateBySyntax(IntPtr engine, [MarshalAs(UnmanagedType.LPUTF8Str)] string syntaxName,
		in SlLineSource source, in SlAnalyzerConfig config);

	[DllImport(NativeLibraryName, EntryPoint = "sl_analyzer_create_by_syntax", CallingConvention = CallingConvention.Cdecl)]
	internal static extern IntPtr AnalyzerCreateBySyntax(IntPtr engine, [MarshalAs(UnmanagedType.LPUTF8Str)] string syntaxName,
		in SlLineSource source, IntPtr config);

	[DllImport(NativeLibraryName, EntryPoint = "sl_analyzer_create_for_document", CallingConvention = CallingConvention.Cdecl)]
	internal static extern IntPtr AnalyzerCreateForDocument(IntPtr engine, [MarshalAs(UnmanagedType.LPUTF8Str)] string? syntaxOrFile,
		IntPtr document, in SlAnalyzerConfig config);

	[DllImport(NativeLibraryName, EntryPoint = "sl_analyzer_create_for_document", CallingConvention = CallingConvention.Cdecl)]
	internal static extern IntPtr AnalyzerCreateForDocument(IntPtr engine, [MarshalAs(UnmanagedType.LPUTF8Str)] string? syntaxOrFile,
		IntPtr document, IntPtr config);

	[DllImport(NativeLibraryName, EntryPoint = "sl_analyzer_destroy", CallingConvention = CallingConvention.Cdecl)]
	internal static extern void AnalyzerDestroy(IntPtr analyzer);

	[DllImport(NativeLibraryName, EntryPoint = "sl_analyzer_apply_edits", CallingConvention = CallingConvention.Cdecl)]
	internal static extern int AnalyzerApplyEdits(IntPtr analyzer, [In] SlLineEdit[]? edits, nuint count,
		in SlBudget localBudget, out SlEditResult outResult);

	[DllImport(NativeLibraryName, EntryPoint = "sl_analyzer_apply_edits", CallingConvention = CallingConvention.Cdecl)]
	internal static extern int AnalyzerApplyEdits(IntPtr analyzer, [In] SlLineEdit[]? edits, nuint count,
		IntPtr localBudget, out SlEditResult outResult);

	[DllImport(NativeLibraryName, EntryPoint = "sl_analyzer_advance_highlight", CallingConvention = CallingConvention.Cdecl)]
	internal static extern int AnalyzerAdvanceHighlight(IntPtr analyzer, uint targetLine,
		in SlBudget budget, out SlAdvanceResult outResult);

	[DllImport(NativeLibraryName, EntryPoint = "sl_analyzer_advance_highlight", CallingConvention = CallingConvention.Cdecl)]
	internal static extern int AnalyzerAdvanceHighlight(IntPtr analyzer, uint targetLine,
		IntPtr budget, out SlAdvanceResult outResult);

	[DllImport(NativeLibraryName, EntryPoint = "sl_analyzer_advance_structure", CallingConvention = CallingConvention.Cdecl)]
	internal static extern int AnalyzerAdvanceStructure(IntPtr analyzer, uint targetLine,
		in SlBudget budget, out SlAdvanceResult outResult);

	[DllImport(NativeLibraryName, EntryPoint = "sl_analyzer_advance_structure", CallingConvention = CallingConvention.Cdecl)]
	internal static extern int AnalyzerAdvanceStructure(IntPtr analyzer, uint targetLine,
		IntPtr budget, out SlAdvanceResult outResult);

	[DllImport(NativeLibraryName, EntryPoint = "sl_analyzer_query_highlight", CallingConvention = CallingConvention.Cdecl)]
	internal static extern int AnalyzerQueryHighlight(IntPtr analyzer, uint startLine, uint lineCount,
		in SlHighlightOptions options, ref SlHighlightOut outHighlight);

	[DllImport(NativeLibraryName, EntryPoint = "sl_analyzer_query_highlight", CallingConvention = CallingConvention.Cdecl)]
	internal static extern int AnalyzerQueryHighlight(IntPtr analyzer, uint startLine, uint lineCount,
		IntPtr options, ref SlHighlightOut outHighlight);

	[DllImport(NativeLibraryName, EntryPoint = "sl_analyzer_query_indent_guides", CallingConvention = CallingConvention.Cdecl)]
	internal static extern int AnalyzerQueryIndentGuides(IntPtr analyzer, uint startLine, uint lineCount,
		in SlBudget budget, ref SlIntBuffer outBuf);

	[DllImport(NativeLibraryName, EntryPoint = "sl_analyzer_query_indent_guides", CallingConvention = CallingConvention.Cdecl)]
	internal static extern int AnalyzerQueryIndentGuides(IntPtr analyzer, uint startLine, uint lineCount,
		IntPtr budget, ref SlIntBuffer outBuf);

	[DllImport(NativeLibraryName, EntryPoint = "sl_analyzer_query_bracket_pairs", CallingConvention = CallingConvention.Cdecl)]
	internal static extern int AnalyzerQueryBracketPairs(IntPtr analyzer, uint startLine, uint lineCount,
		ColumnUnit columnUnit, in SlBudget budget, ref SlIntBuffer outBuf);

	[DllImport(NativeLibraryName, EntryPoint = "sl_analyzer_query_bracket_pairs", CallingConvention = CallingConvention.Cdecl)]
	internal static extern int AnalyzerQueryBracketPairs(IntPtr analyzer, uint startLine, uint lineCount,
		ColumnUnit columnUnit, IntPtr budget, ref SlIntBuffer outBuf);

	[DllImport(NativeLibraryName, EntryPoint = "sl_analyzer_find_matching_bracket", CallingConvention = CallingConvention.Cdecl)]
	[return: MarshalAs(UnmanagedType.I1)]
	internal static extern bool AnalyzerFindMatchingBracket(IntPtr analyzer, uint line, uint col,
		ColumnUnit columnUnit, in SlBudget budget, out SlBracketMatch outMatch);

	[DllImport(NativeLibraryName, EntryPoint = "sl_analyzer_find_matching_bracket", CallingConvention = CallingConvention.Cdecl)]
	[return: MarshalAs(UnmanagedType.I1)]
	internal static extern bool AnalyzerFindMatchingBracket(IntPtr analyzer, uint line, uint col,
		ColumnUnit columnUnit, IntPtr budget, out SlBracketMatch outMatch);

	[DllImport(NativeLibraryName, EntryPoint = "sl_analyzer_highlight_frontier", CallingConvention = CallingConvention.Cdecl)]
	internal static extern uint AnalyzerHighlightFrontier(IntPtr analyzer);

	[DllImport(NativeLibraryName, EntryPoint = "sl_analyzer_structure_frontier", CallingConvention = CallingConvention.Cdecl)]
	internal static extern uint AnalyzerStructureFrontier(IntPtr analyzer);

	[DllImport(NativeLibraryName, EntryPoint = "sl_document_create", CallingConvention = CallingConvention.Cdecl)]
	internal static extern IntPtr DocumentCreate([MarshalAs(UnmanagedType.LPUTF8Str)] string? uri, [In] byte[]? text, nuint textLen);

	[DllImport(NativeLibraryName, EntryPoint = "sl_document_set_text", CallingConvention = CallingConvention.Cdecl)]
	internal static extern int DocumentSetText(IntPtr doc, [In] byte[]? text, nuint textLen);

	[DllImport(NativeLibraryName, EntryPoint = "sl_document_line_count", CallingConvention = CallingConvention.Cdecl)]
	internal static extern uint DocumentLineCount(IntPtr doc);

	[DllImport(NativeLibraryName, EntryPoint = "sl_document_get_uri", CallingConvention = CallingConvention.Cdecl)]
	internal static extern IntPtr DocumentGetUri(IntPtr doc);

	[DllImport(NativeLibraryName, EntryPoint = "sl_document_get_text", CallingConvention = CallingConvention.Cdecl)]
	internal static extern int DocumentGetText(IntPtr doc, [Out] byte[]? outBuf, nuint capacity, out nuint outLen);

	[DllImport(NativeLibraryName, EntryPoint = "sl_document_get_line", CallingConvention = CallingConvention.Cdecl)]
	internal static extern int DocumentGetLine(IntPtr doc, uint line, [Out] byte[]? outBuf, nuint capacity, out nuint outLen);

	[DllImport(NativeLibraryName, EntryPoint = "sl_document_patch", CallingConvention = CallingConvention.Cdecl)]
	internal static extern int DocumentPatch(IntPtr doc, SlRange range, [In] byte[]? newText, nuint newTextLen,
		ColumnUnit columnUnit, out SlLineEdit outEdit);

	[DllImport(NativeLibraryName, EntryPoint = "sl_document_destroy", CallingConvention = CallingConvention.Cdecl)]
	internal static extern void DocumentDestroy(IntPtr doc);
}
