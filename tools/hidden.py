"""Runs a program on its own Windows desktop, so its windows never appear on (or flash over) the user's.

    hidden.py <seconds> <command line for cmd.exe>

Exits with the program's code, or 124 if time ran out. Everything the program started ends with it.
"""
import ctypes as c
import sys
from ctypes import wintypes as w

user = c.WinDLL("user32", use_last_error=True)
kernel = c.WinDLL("kernel32", use_last_error=True)
NAME = "ecology-tests"


class StartupInfo(c.Structure):
    _fields_ = ([("cb", w.DWORD), ("r", w.LPWSTR), ("desktop", w.LPWSTR), ("title", w.LPWSTR)]
                + [(n, w.DWORD) for n in "x y xs ys xc yc fill flags".split()]
                + [("show", w.WORD), ("cb2", w.WORD), ("r2", c.c_void_p), ("i", w.HANDLE), ("o", w.HANDLE), ("e", w.HANDLE)])


class ProcessInfo(c.Structure):
    _fields_ = [("process", w.HANDLE), ("thread", w.HANDLE), ("pid", w.DWORD), ("tid", w.DWORD)]


class JobLimits(c.Structure):  # JOBOBJECT_EXTENDED_LIMIT_INFORMATION
    _fields_ = [("t1", c.c_int64), ("t2", c.c_int64), ("flags", w.DWORD), ("min", c.c_size_t), ("max", c.c_size_t),
                ("count", w.DWORD), ("affinity", c.c_size_t), ("priority", w.DWORD), ("scheduling", w.DWORD),
                ("io", c.c_uint64 * 6), ("memory", c.c_size_t * 4)]


user.CreateDesktopW.restype = w.HANDLE
user.CreateDesktopW.argtypes = [w.LPCWSTR, c.c_void_p, c.c_void_p, w.DWORD, w.DWORD, c.c_void_p]
kernel.CreateProcessW.argtypes = [w.LPCWSTR, w.LPWSTR, c.c_void_p, c.c_void_p, w.BOOL, w.DWORD, c.c_void_p, w.LPCWSTR,
                                  c.c_void_p, c.c_void_p]
kernel.CreateJobObjectW.restype = w.HANDLE
kernel.CreateJobObjectW.argtypes = [c.c_void_p, w.LPCWSTR]
kernel.SetInformationJobObject.argtypes = [w.HANDLE, c.c_int, c.c_void_p, w.DWORD]
kernel.AssignProcessToJobObject.argtypes = [w.HANDLE, w.HANDLE]
kernel.TerminateJobObject.argtypes = [w.HANDLE, w.UINT]
kernel.ResumeThread.argtypes = [w.HANDLE]
kernel.WaitForSingleObject.argtypes = [w.HANDLE, w.DWORD]
kernel.GetExitCodeProcess.argtypes = [w.HANDLE, c.c_void_p]


def need(ok, what):
    if not ok:
        sys.exit("%s failed: %d" % (what, c.get_last_error()))
    return ok


need(user.CreateDesktopW(NAME, None, None, 0, 0x10000000, None), "CreateDesktop")
job = need(kernel.CreateJobObjectW(None, None), "CreateJobObject")
limits = JobLimits(flags=0x2000)  # kill everything when the job closes
need(kernel.SetInformationJobObject(job, 9, c.byref(limits), c.sizeof(limits)), "SetInformationJobObject")
start, info = StartupInfo(), ProcessInfo()
start.cb, start.desktop = c.sizeof(start), NAME
line = c.create_unicode_buffer('cmd.exe /d /s /c "%s"' % " ".join(sys.argv[2:]))
need(kernel.CreateProcessW(None, line, None, None, False, 0x4, None, None, c.byref(start), c.byref(info)), "CreateProcess")
need(kernel.AssignProcessToJobObject(job, info.process), "AssignProcessToJobObject")
kernel.ResumeThread(info.thread)
code = w.DWORD(124)
if kernel.WaitForSingleObject(info.process, int(float(sys.argv[1]) * 1000)) == 0:
    kernel.GetExitCodeProcess(info.process, c.byref(code))
kernel.TerminateJobObject(job, 124)
sys.exit(code.value & 0xFF)
