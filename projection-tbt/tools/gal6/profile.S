/* SPDX-License-Identifier: AGPL-3.0-only
 * Creta GAL6 additions to the TBT mod. Relative to the mod's own navbridge.
 * Share its bounded text conversion, but never pass energy to the steps parser.
 */
.syntax unified
.thumb
.text
.org 0x7fc
cmp r3,#2
.org 0x854
b.w letter
.org 0x860
prefix:
.org 0x910
b.w after_dump
nop
step:
.org 0x10d6
consumed:
.org 0x15ac
letter:
  subs r3,r1,#0
  uxtb r3,r3
  cmp r3,#8
  beq energy
  cmp r3,#6
  ite eq
  moveq r3,#83
  movne r3,#80
  b.w prefix
energy:
  movs r3,#69
  b.w prefix
after_dump:
  ldr r3,[sp,#0x34]
  uxtb r3,r3
  cmp r3,#8
  beq.w consumed
  ldr r3,[sp,#0x20]
  mov.w r11,#0
  b.w step
.balign 4
media:
  /* 8007 is handled by the original video focus handler. 8014 contains
     optional timing data. This fixed profile keeps its advertised config. */
  beq focus
  movw r0,#0x8014
  cmp r7,r0
  bne unknown
  movs r7,#0
  adr r0,links
  ldr r2,[r0]
  add r0,r2
  bx r0
focus:
  adr r0,links
  ldr r2,[r0,#4]
  add r0,r2
  bx r0
unknown:
  adr r0,links
  ldr r2,[r0,#8]
  add r0,r2
  bx r0
.balign 4
links: .word 0,0,0
