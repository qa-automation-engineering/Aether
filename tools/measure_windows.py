"""Run a command tree in a Windows Job limited to two CPUs and 4 GiB committed memory."""
import argparse
import ctypes
from ctypes import wintypes as win
import json
from pathlib import Path
import os
import subprocess
import sys
import time

SIZE = ctypes.c_size_t


class BasicLimits(ctypes.Structure):
    _fields_ = [("processTime", ctypes.c_int64), ("jobTime", ctypes.c_int64),
                ("flags", win.DWORD), ("workingSetMin", SIZE), ("workingSetMax", SIZE),
                ("active", win.DWORD), ("affinity", SIZE), ("priority", win.DWORD),
                ("schedule", win.DWORD)]


class IOCounts(ctypes.Structure):
    _fields_ = [(name, ctypes.c_uint64) for name in
                ("readOps", "writeOps", "otherOps", "readBytes", "writeBytes", "otherBytes")]


class JobLimits(ctypes.Structure):
    _fields_ = [("basic", BasicLimits), ("io", IOCounts), ("processMemory", SIZE),
                ("jobMemory", SIZE), ("peakProcessMemory", SIZE), ("peakJobMemory", SIZE)]


def measure(output, timeout, command):
    if os.name != "nt":
        raise RuntimeError("The job-object measurement requires Windows")
    if not command or timeout <= 0 or output.exists():
        raise ValueError("A command, positive timeout and new output path are required")
    kernel = ctypes.WinDLL("kernel32", use_last_error=True)

    def bind(name, result, args):
        fn = getattr(kernel, name)
        fn.argtypes, fn.restype = args, result
        return fn

    def check(ok):
        if not ok:
            raise ctypes.WinError(ctypes.get_last_error())
        return ok

    create = bind("CreateJobObjectW", win.HANDLE, [win.LPVOID, win.LPCWSTR])
    set_info = bind("SetInformationJobObject", win.BOOL, [win.HANDLE, ctypes.c_int, win.LPVOID, win.DWORD])
    get_info = bind("QueryInformationJobObject", win.BOOL, [win.HANDLE, ctypes.c_int, win.LPVOID, win.DWORD, win.LPVOID])
    assign = bind("AssignProcessToJobObject", win.BOOL, [win.HANDLE, win.HANDLE])
    kill = bind("TerminateJobObject", win.BOOL, [win.HANDLE, win.UINT])
    open_process = bind("OpenProcess", win.HANDLE, [win.DWORD, win.BOOL, win.DWORD])
    close = bind("CloseHandle", win.BOOL, [win.HANDLE])
    current = bind("GetCurrentProcess", win.HANDLE, [])()
    affinity = bind("GetProcessAffinityMask", win.BOOL, [win.HANDLE, ctypes.POINTER(SIZE), ctypes.POINTER(SIZE)])
    available, system = SIZE(), SIZE()
    check(affinity(current, ctypes.byref(available), ctypes.byref(system)))
    cpus = [i for i in range(ctypes.sizeof(SIZE)*8) if available.value & (1 << i)][:2]
    if len(cpus) != 2:
        raise RuntimeError("Two logical processors are required")
    limits = JobLimits()
    limits.basic.affinity = sum(1 << i for i in cpus)
    limits.basic.flags = 0x10 | 0x200 | 0x2000  # AFFINITY, JOB_MEMORY, KILL_ON_JOB_CLOSE
    limits.jobMemory = 4 * 1024**3
    job = check(create(None,None))
    try:
        check(set_info(job,9,ctypes.byref(limits),ctypes.sizeof(limits)))
        # The child waits until job assignment succeeds before starting any descendant.
        with subprocess.Popen([sys.executable,__file__,"--inside",*command],stdin=subprocess.PIPE) as worker:
            try:
                proc = check(open_process(0x0100 | 0x0001,False,worker.pid))
                try:
                    check(assign(job,proc))
                finally:
                    close(proc)
                start = time.monotonic()
                timed_out = False
                worker.stdin.write(b"go\n")
                worker.stdin.close()
                try:
                    worker.wait(timeout=timeout)
                except subprocess.TimeoutExpired:
                    timed_out = True
                    check(kill(job,124))
                    worker.wait(timeout=10)
                check(get_info(job,9,ctypes.byref(limits),ctypes.sizeof(limits),None))
                result = dict(cpuIndices=cpus,jobMemoryLimitBytes=limits.jobMemory,
                              peakJobCommitBytes=limits.peakJobMemory,seconds=round(time.monotonic()-start,3),
                              timeout=timed_out,exit=worker.returncode)
                with output.open("x",encoding="utf-8") as file:
                    json.dump(result,file,indent=2)
                return 124 if timed_out else worker.returncode
            finally:
                if worker.poll() is None:
                    worker.kill()
    finally:
        close(job)


if __name__ == "__main__":
    if sys.argv[1:2] == ["--inside"]:
        if sys.stdin.buffer.readline() != b"go\n":
            sys.exit(125)
        sys.exit(subprocess.run(sys.argv[2:]).returncode)
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("output",type=Path)
    parser.add_argument("timeout",type=int)
    parser.add_argument("command",nargs=argparse.REMAINDER)
    args=parser.parse_args()
    sys.exit(measure(args.output,args.timeout,args.command))
