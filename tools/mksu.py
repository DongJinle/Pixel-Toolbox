"""Writes src/main/jniLibs/arm64-v8a/libsu.so: a tiny static arm64 program that runs
/system/bin/su with its own arguments through the execve system call.

Android 17 QPR2's libc turns every execve() into execveat, which KernelSU before 3.3.0
does not intercept, so `su` looks missing even to apps that were granted root.

    ldr  x3, [sp]            // argc
    add  x1, sp, #8          // argv
    add  x2, x1, x3, lsl #3
    add  x2, x2, #8          // envp
    adr  x0, path            // "/system/bin/su"
    add  x4, x0, #12         // "su"
    str  x4, [x1]            // argv[0]
    mov  x8, #221            // __NR_execve
    svc  #0
    mov  x0, #127            // only reached when su cannot be run
    mov  x8, #93             // __NR_exit
    svc  #0
"""
import pathlib
import struct

BASE, CODE = 0x400000, 64 + 56
INS = [0xF94003E3, 0x910023E1, 0x8B030C22, 0x91002042, None, 0x91003004, 0xF9000024,
       0xD2800000 | 221 << 5 | 8, 0xD4000001, 0xD2800000 | 127 << 5, 0xD2800000 | 93 << 5 | 8, 0xD4000001]
delta = (len(INS) - 4) * 4  # path follows the code
INS[4] = 0x10000000 | (delta & 3) << 29 | (delta >> 2) << 5
body = b"".join(struct.pack("<I", i) for i in INS) + b"/system/bin/su\0"
size = CODE + len(body)
elf = b"\x7fELF\2\1\1".ljust(16, b"\0") + struct.pack("<HHIQQQIHHHHHH", 2, 183, 1, BASE + CODE, 64, 0, 0, 64, 56, 1, 0, 0, 0)
elf += struct.pack("<IIQQQQQQ", 1, 5, 0, BASE, BASE, size, size, 0x10000) + body
out = pathlib.Path(__file__).resolve().parent.parent / "src/main/jniLibs/arm64-v8a/libsu.so"
out.write_bytes(elf)
