import { execFileSync } from "node:child_process";
import crypto from "node:crypto";
import fs from "node:fs";
import path from "node:path";

/**
 * 零原生依赖的 Windows ConPTY 桥接源码（严格使用 C# 5.0 语法以兼容系统内置 .NET Framework 4.x `csc.exe`）。
 *
 * 协议与 Linux/macOS 的 Python PTY 桥接完全一致：
 * - 入参：`<cols> <rows> <commandLine>`
 * - stdin：UTF-8 JSON 行帧（`i`=输入 base64，`r`=resize，`s`=信号 SIGINT/SIGTERM）
 * - stdout：原始 ConPTY 字节流（完整保留 ANSI 色彩、光标控制与行编辑）
 */
const CONPTY_BRIDGE_CS = String.raw`
using System;
using System.IO;
using System.Runtime.InteropServices;
using System.Text;
using System.Text.RegularExpressions;
using System.Threading;

namespace ApsisConPty {
    internal static class Program {
        private const uint EXTENDED_STARTUPINFO_PRESENT = 0x00080000;
        private const int STARTF_USESTDHANDLES = 0x00000100;
        private const int PROC_THREAD_ATTRIBUTE_PSEUDOCONSOLE = 0x00020016;
        private const uint INFINITE = 0xFFFFFFFF;
        private const uint JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE = 0x00002000;
        private const int JobObjectExtendedLimitInformation = 9;

        private static readonly Regex ReType = new Regex("\"t\"\\s*:\\s*\"([^\"]+)\"", RegexOptions.Compiled);
        private static readonly Regex ReData = new Regex("\"d\"\\s*:\\s*\"([^\"]*)\"", RegexOptions.Compiled);
        private static readonly Regex ReCols = new Regex("\"c\"\\s*:\\s*(\\d+)", RegexOptions.Compiled);
        private static readonly Regex ReRows = new Regex("\"r\"\\s*:\\s*(\\d+)", RegexOptions.Compiled);
        private static readonly Regex ReSig = new Regex("\"sig\"\\s*:\\s*\"([^\"]+)\"", RegexOptions.Compiled);

        private static readonly object InputLock = new object();
        private static IntPtr _hPC = IntPtr.Zero;
        private static IntPtr _inputWrite = IntPtr.Zero;
        private static IntPtr _outputRead = IntPtr.Zero;
        private static IntPtr _hProcess = IntPtr.Zero;
        private static int _pcClosed = 0;

        [StructLayout(LayoutKind.Sequential)]
        private struct COORD {
            public short X;
            public short Y;
        }

        [StructLayout(LayoutKind.Sequential)]
        private struct SECURITY_ATTRIBUTES {
            public int nLength;
            public IntPtr lpSecurityDescriptor;
            public bool bInheritHandle;
        }

        [StructLayout(LayoutKind.Sequential, CharSet = CharSet.Unicode)]
        private struct STARTUPINFO {
            public int cb;
            public string lpReserved;
            public string lpDesktop;
            public string lpTitle;
            public int dwX;
            public int dwY;
            public int dwXSize;
            public int dwYSize;
            public int dwXCountChars;
            public int dwYCountChars;
            public int dwFillAttribute;
            public int dwFlags;
            public short wShowWindow;
            public short cbReserved2;
            public IntPtr lpReserved2;
            public IntPtr hStdInput;
            public IntPtr hStdOutput;
            public IntPtr hStdError;
        }

        [StructLayout(LayoutKind.Sequential)]
        private struct STARTUPINFOEX {
            public STARTUPINFO StartupInfo;
            public IntPtr lpAttributeList;
        }

        [StructLayout(LayoutKind.Sequential)]
        private struct PROCESS_INFORMATION {
            public IntPtr hProcess;
            public IntPtr hThread;
            public int dwProcessId;
            public int dwThreadId;
        }

        [StructLayout(LayoutKind.Sequential)]
        private struct JOBOBJECT_BASIC_LIMIT_INFORMATION {
            public long PerProcessUserTimeLimit;
            public long PerJobUserTimeLimit;
            public uint LimitFlags;
            public UIntPtr MinimumWorkingSetSize;
            public UIntPtr MaximumWorkingSetSize;
            public uint ActiveProcessLimit;
            public UIntPtr Affinity;
            public uint PriorityClass;
            public uint SchedulingClass;
        }

        [StructLayout(LayoutKind.Sequential)]
        private struct IO_COUNTERS {
            public ulong ReadOperationCount;
            public ulong WriteOperationCount;
            public ulong OtherOperationCount;
            public ulong ReadTransferCount;
            public ulong WriteTransferCount;
            public ulong OtherTransferCount;
        }

        [StructLayout(LayoutKind.Sequential)]
        private struct JOBOBJECT_EXTENDED_LIMIT_INFORMATION {
            public JOBOBJECT_BASIC_LIMIT_INFORMATION BasicLimitInformation;
            public IO_COUNTERS IoInfo;
            public UIntPtr ProcessMemoryLimit;
            public UIntPtr JobMemoryLimit;
            public UIntPtr PeakProcessMemoryUsed;
            public UIntPtr PeakJobMemoryUsed;
        }

        [DllImport("kernel32.dll", SetLastError = true)]
        private static extern bool CreatePipe(out IntPtr hReadPipe, out IntPtr hWritePipe, ref SECURITY_ATTRIBUTES lpPipeAttributes, uint nSize);

        [DllImport("kernel32.dll", SetLastError = true)]
        private static extern int CreatePseudoConsole(COORD size, IntPtr hInput, IntPtr hOutput, uint dwFlags, out IntPtr phPC);

        [DllImport("kernel32.dll", SetLastError = true)]
        private static extern int ResizePseudoConsole(IntPtr hPC, COORD size);

        [DllImport("kernel32.dll", SetLastError = true)]
        private static extern void ClosePseudoConsole(IntPtr hPC);

        [DllImport("kernel32.dll", SetLastError = true)]
        private static extern bool InitializeProcThreadAttributeList(IntPtr lpAttributeList, int dwAttributeCount, int dwFlags, ref IntPtr lpSize);

        [DllImport("kernel32.dll", SetLastError = true)]
        private static extern bool UpdateProcThreadAttribute(IntPtr lpAttributeList, uint dwFlags, IntPtr attribute, IntPtr lpValue, IntPtr cbSize, IntPtr lpPreviousValue, IntPtr lpReturnSize);

        [DllImport("kernel32.dll", SetLastError = true)]
        private static extern void DeleteProcThreadAttributeList(IntPtr lpAttributeList);

        [DllImport("kernel32.dll", SetLastError = true, CharSet = CharSet.Unicode)]
        private static extern bool CreateProcessW(
            string lpApplicationName,
            StringBuilder lpCommandLine,
            IntPtr lpProcessAttributes,
            IntPtr lpThreadAttributes,
            bool bInheritHandles,
            uint dwCreationFlags,
            IntPtr lpEnvironment,
            string lpCurrentDirectory,
            ref STARTUPINFOEX lpStartupInfo,
            out PROCESS_INFORMATION lpProcessInformation);

        [DllImport("kernel32.dll", SetLastError = true, CharSet = CharSet.Unicode)]
        private static extern IntPtr CreateJobObjectW(IntPtr lpJobAttributes, string lpName);

        [DllImport("kernel32.dll", SetLastError = true)]
        private static extern bool SetInformationJobObject(IntPtr hJob, int jobObjectInfoClass, IntPtr lpJobObjectInfo, uint cbJobObjectInfoLength);

        [DllImport("kernel32.dll", SetLastError = true)]
        private static extern bool AssignProcessToJobObject(IntPtr hJob, IntPtr hProcess);

        [DllImport("kernel32.dll", SetLastError = true)]
        private static extern uint WaitForSingleObject(IntPtr hHandle, uint dwMilliseconds);

        [DllImport("kernel32.dll", SetLastError = true)]
        private static extern bool GetExitCodeProcess(IntPtr hProcess, out uint lpExitCode);

        [DllImport("kernel32.dll", SetLastError = true)]
        private static extern bool TerminateProcess(IntPtr hProcess, uint uExitCode);

        [DllImport("kernel32.dll", SetLastError = true)]
        private static extern bool ReadFile(IntPtr hFile, byte[] lpBuffer, uint nNumberOfBytesToRead, out uint lpNumberOfBytesRead, IntPtr lpOverlapped);

        [DllImport("kernel32.dll", SetLastError = true)]
        private static extern bool WriteFile(IntPtr hFile, byte[] lpBuffer, uint nNumberOfBytesToWrite, out uint lpNumberOfBytesWritten, IntPtr lpOverlapped);

        [DllImport("kernel32.dll", SetLastError = true)]
        private static extern bool CloseHandle(IntPtr hObject);

        private static short ClampCols(int value) {
            if (value < 20) return 20;
            if (value > 240) return 240;
            return (short)value;
        }

        private static short ClampRows(int value) {
            if (value < 8) return 8;
            if (value > 120) return 120;
            return (short)value;
        }

        private static void SafeCloseHandle(ref IntPtr handle) {
            IntPtr h = Interlocked.Exchange(ref handle, IntPtr.Zero);
            if (h != IntPtr.Zero && h != new IntPtr(-1)) {
                CloseHandle(h);
            }
        }

        private static void ClosePseudoConsoleOnce() {
            if (Interlocked.Exchange(ref _pcClosed, 1) == 0) {
                IntPtr pc = Interlocked.Exchange(ref _hPC, IntPtr.Zero);
                if (pc != IntPtr.Zero) {
                    ClosePseudoConsole(pc);
                }
            }
        }

        private static void WriteAllToInput(byte[] data) {
            if (data == null || data.Length == 0) return;
            lock (InputLock) {
                IntPtr handle = _inputWrite;
                if (handle == IntPtr.Zero || handle == new IntPtr(-1)) return;
                int offset = 0;
                while (offset < data.Length) {
                    uint remaining = (uint)(data.Length - offset);
                    byte[] slice;
                    if (offset == 0) {
                        slice = data;
                    } else {
                        slice = new byte[remaining];
                        Buffer.BlockCopy(data, offset, slice, 0, (int)remaining);
                    }
                    uint written = 0;
                    if (!WriteFile(handle, slice, remaining, out written, IntPtr.Zero) || written == 0) {
                        break;
                    }
                    offset += (int)written;
                }
            }
        }

        private static void OutputPump() {
            Stream stdout = Console.OpenStandardOutput();
            byte[] buffer = new byte[4096];
            try {
                while (true) {
                    IntPtr handle = _outputRead;
                    if (handle == IntPtr.Zero || handle == new IntPtr(-1)) break;
                    uint read = 0;
                    if (!ReadFile(handle, buffer, (uint)buffer.Length, out read, IntPtr.Zero) || read == 0) {
                        break;
                    }
                    stdout.Write(buffer, 0, (int)read);
                    stdout.Flush();
                }
            } catch {
                // Pipe closed or stdout disconnected
            }
        }

        private static void HandleFrame(string line, short defaultCols, short defaultRows) {
            if (string.IsNullOrEmpty(line)) return;
            Match typeMatch = ReType.Match(line);
            if (!typeMatch.Success) return;
            string kind = typeMatch.Groups[1].Value;

            if (kind == "i") {
                Match dataMatch = ReData.Match(line);
                if (!dataMatch.Success) return;
                string b64 = dataMatch.Groups[1].Value;
                if (string.IsNullOrEmpty(b64)) return;
                try {
                    byte[] raw = Convert.FromBase64String(b64);
                    WriteAllToInput(raw);
                } catch {
                    // Ignore malformed base64
                }
            } else if (kind == "r") {
                int cols = defaultCols;
                int rows = defaultRows;
                Match cm = ReCols.Match(line);
                Match rm = ReRows.Match(line);
                if (cm.Success) int.TryParse(cm.Groups[1].Value, out cols);
                if (rm.Success) int.TryParse(rm.Groups[1].Value, out rows);
                COORD size = new COORD();
                size.X = ClampCols(cols);
                size.Y = ClampRows(rows);
                lock (InputLock) {
                    if (_hPC != IntPtr.Zero) {
                        ResizePseudoConsole(_hPC, size);
                    }
                }
            } else if (kind == "s") {
                Match sigMatch = ReSig.Match(line);
                string sig = sigMatch.Success ? sigMatch.Groups[1].Value : "SIGINT";
                if (sig == "SIGINT") {
                    WriteAllToInput(new byte[] { 0x03 });
                } else if (sig == "SIGTERM") {
                    IntPtr proc = _hProcess;
                    if (proc != IntPtr.Zero) {
                        TerminateProcess(proc, 143);
                    }
                }
            }
        }

        private static void InputPump(short defaultCols, short defaultRows) {
            try {
                using (Stream stdin = Console.OpenStandardInput())
                using (StreamReader reader = new StreamReader(stdin, new UTF8Encoding(false))) {
                    string line;
                    while ((line = reader.ReadLine()) != null) {
                        HandleFrame(line, defaultCols, defaultRows);
                    }
                }
            } catch {
                // Ignore stdin errors
            } finally {
                IntPtr proc = _hProcess;
                if (proc != IntPtr.Zero) {
                    try {
                        uint code;
                        if (GetExitCodeProcess(proc, out code) && code == 259) {
                            TerminateProcess(proc, 0);
                        }
                    } catch {
                        // Ignore
                    }
                }
                ClosePseudoConsoleOnce();
            }
        }

        private static IntPtr CreateKillOnCloseJob() {
            try {
                IntPtr hJob = CreateJobObjectW(IntPtr.Zero, null);
                if (hJob == IntPtr.Zero) return IntPtr.Zero;
                JOBOBJECT_EXTENDED_LIMIT_INFORMATION info = new JOBOBJECT_EXTENDED_LIMIT_INFORMATION();
                info.BasicLimitInformation.LimitFlags = JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE;
                int length = Marshal.SizeOf(typeof(JOBOBJECT_EXTENDED_LIMIT_INFORMATION));
                IntPtr ptr = Marshal.AllocHGlobal(length);
                try {
                    Marshal.StructureToPtr(info, ptr, false);
                    if (!SetInformationJobObject(hJob, JobObjectExtendedLimitInformation, ptr, (uint)length)) {
                        CloseHandle(hJob);
                        return IntPtr.Zero;
                    }
                } finally {
                    Marshal.FreeHGlobal(ptr);
                }
                return hJob;
            } catch {
                return IntPtr.Zero;
            }
        }

        public static int Main(string[] args) {
            if (args.Length < 3) {
                Console.Error.WriteLine("Usage: apsis-conpty <cols> <rows> <commandLine>");
                return 2;
            }

            int parsedCols = 88;
            int parsedRows = 26;
            int.TryParse(args[0], out parsedCols);
            int.TryParse(args[1], out parsedRows);
            short cols = ClampCols(parsedCols);
            short rows = ClampRows(parsedRows);
            string commandLine = args[2];

            SECURITY_ATTRIBUTES sa = new SECURITY_ATTRIBUTES();
            sa.nLength = Marshal.SizeOf(typeof(SECURITY_ATTRIBUTES));
            sa.bInheritHandle = false;
            sa.lpSecurityDescriptor = IntPtr.Zero;

            IntPtr inputRead = IntPtr.Zero;
            IntPtr outputWrite = IntPtr.Zero;
            IntPtr attrList = IntPtr.Zero;
            IntPtr hJob = IntPtr.Zero;
            PROCESS_INFORMATION pi = new PROCESS_INFORMATION();

            try {
                if (!CreatePipe(out inputRead, out _inputWrite, ref sa, 0)) {
                    Console.Error.WriteLine("CreatePipe(input) failed: " + Marshal.GetLastWin32Error());
                    return 1;
                }
                if (!CreatePipe(out _outputRead, out outputWrite, ref sa, 0)) {
                    Console.Error.WriteLine("CreatePipe(output) failed: " + Marshal.GetLastWin32Error());
                    return 1;
                }

                COORD size = new COORD();
                size.X = cols;
                size.Y = rows;
                int hr = CreatePseudoConsole(size, inputRead, outputWrite, 0, out _hPC);
                if (hr != 0 || _hPC == IntPtr.Zero) {
                    Console.Error.WriteLine("CreatePseudoConsole failed: 0x" + hr.ToString("X8"));
                    return 1;
                }

                IntPtr attrSize = IntPtr.Zero;
                InitializeProcThreadAttributeList(IntPtr.Zero, 1, 0, ref attrSize);
                if (attrSize == IntPtr.Zero) {
                    Console.Error.WriteLine("InitializeProcThreadAttributeList(size) failed: " + Marshal.GetLastWin32Error());
                    return 1;
                }

                attrList = Marshal.AllocHGlobal(attrSize);
                if (!InitializeProcThreadAttributeList(attrList, 1, 0, ref attrSize)) {
                    Console.Error.WriteLine("InitializeProcThreadAttributeList failed: " + Marshal.GetLastWin32Error());
                    return 1;
                }

                if (!UpdateProcThreadAttribute(
                    attrList,
                    0,
                    (IntPtr)PROC_THREAD_ATTRIBUTE_PSEUDOCONSOLE,
                    _hPC,
                    (IntPtr)IntPtr.Size,
                    IntPtr.Zero,
                    IntPtr.Zero)) {
                    Console.Error.WriteLine("UpdateProcThreadAttribute failed: " + Marshal.GetLastWin32Error());
                    return 1;
                }

                STARTUPINFOEX siEx = new STARTUPINFOEX();
                siEx.StartupInfo.cb = Marshal.SizeOf(typeof(STARTUPINFOEX));
                // Prevent the child from inheriting the bridge's redirected stdin/stdout/stderr pipes.
                siEx.StartupInfo.dwFlags = STARTF_USESTDHANDLES;
                siEx.StartupInfo.hStdInput = IntPtr.Zero;
                siEx.StartupInfo.hStdOutput = IntPtr.Zero;
                siEx.StartupInfo.hStdError = IntPtr.Zero;
                siEx.lpAttributeList = attrList;

                StringBuilder cmdBuilder = new StringBuilder(commandLine);
                if (!CreateProcessW(
                    null,
                    cmdBuilder,
                    IntPtr.Zero,
                    IntPtr.Zero,
                    false,
                    EXTENDED_STARTUPINFO_PRESENT,
                    IntPtr.Zero,
                    null,
                    ref siEx,
                    out pi)) {
                    Console.Error.WriteLine("CreateProcessW failed: " + Marshal.GetLastWin32Error());
                    return 1;
                }

                _hProcess = pi.hProcess;
                if (pi.hThread != IntPtr.Zero) {
                    CloseHandle(pi.hThread);
                    pi.hThread = IntPtr.Zero;
                }

                // Child holds ConPTY pipe ends now; close parent duplicates so EOF propagates properly.
                SafeCloseHandle(ref inputRead);
                SafeCloseHandle(ref outputWrite);

                hJob = CreateKillOnCloseJob();
                if (hJob != IntPtr.Zero) {
                    try {
                        AssignProcessToJobObject(hJob, pi.hProcess);
                    } catch {
                        // Non-fatal if already in a nested incompatible job object
                    }
                }

                Thread outputThread = new Thread(new ThreadStart(OutputPump));
                outputThread.IsBackground = true;
                outputThread.Start();

                Thread inputThread = new Thread(new ThreadStart(delegate {
                    InputPump(cols, rows);
                }));
                inputThread.IsBackground = true;
                inputThread.Start();

                WaitForSingleObject(pi.hProcess, INFINITE);

                uint exitCode = 0;
                if (!GetExitCodeProcess(pi.hProcess, out exitCode)) {
                    exitCode = 0;
                }

                ClosePseudoConsoleOnce();
                outputThread.Join(500);
                return (int)exitCode;
            } finally {
                ClosePseudoConsoleOnce();
                SafeCloseHandle(ref inputRead);
                SafeCloseHandle(ref outputWrite);
                lock (InputLock) {
                    SafeCloseHandle(ref _inputWrite);
                }
                SafeCloseHandle(ref _outputRead);
                if (attrList != IntPtr.Zero) {
                    DeleteProcThreadAttributeList(attrList);
                    Marshal.FreeHGlobal(attrList);
                    attrList = IntPtr.Zero;
                }
                if (hJob != IntPtr.Zero) {
                    CloseHandle(hJob);
                    hJob = IntPtr.Zero;
                }
                SafeCloseHandle(ref _hProcess);
            }
        }
    }
}
`;

const compiledBridgeCache = new Map<string, string>();

/** 查找系统内置 .NET Framework 4.x `csc.exe`，用于零外部依赖编译 ConPTY 桥接程序。 */
export function findDotNetCscExe(env: NodeJS.ProcessEnv = process.env): string | null {
  const sysRoot = env.SystemRoot?.trim() || env.WINDIR?.trim() || "C:\\Windows";
  const frameworkBases = [
    path.join(sysRoot, "Microsoft.NET", "Framework64"),
    path.join(sysRoot, "Microsoft.NET", "Framework"),
  ];

  for (const base of frameworkBases) {
    const preferred = path.join(base, "v4.0.30319", "csc.exe");
    if (fs.existsSync(preferred)) return preferred;
    try {
      const entries = fs
        .readdirSync(base)
        .filter((name) => /^v4\./i.test(name))
        .sort()
        .reverse();
      for (const entry of entries) {
        const candidate = path.join(base, entry, "csc.exe");
        if (fs.existsSync(candidate)) return candidate;
      }
    } catch {
      // Directory missing or inaccessible
    }
  }
  return null;
}

/**
 * 确保 `cacheDir` 下存在与当前 `CONPTY_BRIDGE_CS` 源码哈希匹配的 `apsis-conpty-<hash>.exe`。
 * 若不存在则调用系统自带 `csc.exe` 原子编译并清理旧哈希残留。
 */
export function ensureWindowsConPtyBridge(cacheDir: string): string {
  const hash = crypto.createHash("sha256").update(CONPTY_BRIDGE_CS, "utf8").digest("hex").slice(0, 12);
  const resolvedDir = path.resolve(cacheDir);
  const targetName = `apsis-conpty-${hash}.exe`;
  const targetExe = path.join(resolvedDir, targetName);

  const cached = compiledBridgeCache.get(resolvedDir);
  if (cached === targetExe && fs.existsSync(targetExe)) {
    return targetExe;
  }

  fs.mkdirSync(resolvedDir, { recursive: true });
  if (fs.existsSync(targetExe)) {
    compiledBridgeCache.set(resolvedDir, targetExe);
    return targetExe;
  }

  const cscExe = findDotNetCscExe();
  if (!cscExe) {
    throw new Error("未找到系统自带 .NET Framework csc.exe，无法编译 Windows ConPTY 终端桥接程序");
  }

  const nonce = `${process.pid}-${Date.now()}-${crypto.randomBytes(4).toString("hex")}`;
  const tmpCs = path.join(resolvedDir, `.apsis-conpty-${nonce}.cs`);
  const tmpExe = path.join(resolvedDir, `.apsis-conpty-${nonce}.exe`);

  try {
    fs.writeFileSync(tmpCs, CONPTY_BRIDGE_CS, "utf8");
    execFileSync(
      cscExe,
      ["/nologo", "/optimize+", "/target:exe", `/out:${tmpExe}`, tmpCs],
      {
        stdio: ["ignore", "pipe", "pipe"],
        timeout: 30_000,
        windowsHide: true,
      },
    );
    try {
      fs.renameSync(tmpExe, targetExe);
    } catch (err) {
      // 并发编译时若目标文件已就绪则直接复用
      if (!fs.existsSync(targetExe)) {
        throw err;
      }
    }
  } finally {
    try {
      if (fs.existsSync(tmpCs)) fs.unlinkSync(tmpCs);
    } catch {
      // ignore cleanup error
    }
    try {
      if (fs.existsSync(tmpExe)) fs.unlinkSync(tmpExe);
    } catch {
      // ignore cleanup error
    }
  }

  // 清理旧版本哈希的桥接二进制
  try {
    for (const entry of fs.readdirSync(resolvedDir)) {
      if (entry.startsWith("apsis-conpty-") && entry.endsWith(".exe") && entry !== targetName) {
        try {
          fs.unlinkSync(path.join(resolvedDir, entry));
        } catch {
          // 可能仍被旧进程占用，忽略
        }
      }
    }
  } catch {
    // ignore
  }

  compiledBridgeCache.set(resolvedDir, targetExe);
  return targetExe;
}
