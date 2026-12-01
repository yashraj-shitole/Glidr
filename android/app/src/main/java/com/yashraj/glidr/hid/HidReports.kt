package com.yashraj.glidr.hid

/** Report encoders. Each encoder writes into a caller-owned buffer so the hot path never allocates. */
object HidReports {
    const val BUTTON_LEFT = 1
    const val BUTTON_RIGHT = 2
    const val BUTTON_MIDDLE = 4

    const val MOD_CTRL = 0x01
    const val MOD_SHIFT = 0x02
    const val MOD_ALT = 0x04
    const val MOD_GUI = 0x08
    const val MOD_ALTGR = 0x40 // right alt

    fun mouse(buf: ByteArray, buttons: Int, dx: Int, dy: Int, wheel: Int = 0, pan: Int = 0) {
        buf[0] = buttons.toByte()
        buf[1] = dx.coerceIn(-127, 127).toByte()
        buf[2] = dy.coerceIn(-127, 127).toByte()
        buf[3] = wheel.coerceIn(-127, 127).toByte()
        buf[4] = pan.coerceIn(-127, 127).toByte()
    }

    /** [keys] holds up to six usage codes; unused slots must be 0. */
    fun keyboard(buf: ByteArray, modifiers: Int, k0: Int = 0, k1: Int = 0, k2: Int = 0, k3: Int = 0, k4: Int = 0, k5: Int = 0) {
        buf[0] = modifiers.toByte()
        buf[1] = 0
        buf[2] = k0.toByte()
        buf[3] = k1.toByte()
        buf[4] = k2.toByte()
        buf[5] = k3.toByte()
        buf[6] = k4.toByte()
        buf[7] = k5.toByte()
    }

    /** D-pad bits for [hatValue]. */
    const val DPAD_UP = 1
    const val DPAD_RIGHT = 2
    const val DPAD_DOWN = 4
    const val DPAD_LEFT = 8

    /** Hat switch value for a set of D-pad bits: 0 = up, clockwise to 7 = up-left, 8 = centred. */
    fun hatValue(dpad: Int): Int {
        val x = (if (dpad and DPAD_RIGHT != 0) 1 else 0) - (if (dpad and DPAD_LEFT != 0) 1 else 0)
        val y = (if (dpad and DPAD_DOWN != 0) 1 else 0) - (if (dpad and DPAD_UP != 0) 1 else 0)
        return when {
            x == 0 && y < 0 -> 0
            x > 0 && y < 0 -> 1
            x > 0 && y == 0 -> 2
            x > 0 -> 3
            x == 0 && y > 0 -> 4
            x < 0 && y > 0 -> 5
            x < 0 && y == 0 -> 6
            x < 0 -> 7
            else -> 8
        }
    }

    /** Sticks are -1..1 (down and right positive), triggers 0..1. */
    fun gamepad(buf: ByteArray, buttons: Int, dpad: Int, lx: Float, ly: Float, rx: Float, ry: Float, lt: Float, rt: Float) {
        buf[0] = (buttons and 0xFF).toByte()
        buf[1] = ((buttons shr 8) and 0xFF).toByte()
        buf[2] = hatValue(dpad).toByte()
        axis(buf, 3, lx)
        axis(buf, 5, ly)
        axis(buf, 7, rx)
        axis(buf, 9, ry)
        buf[11] = (lt.coerceIn(0f, 1f) * 255f + 0.5f).toInt().toByte()
        buf[12] = (rt.coerceIn(0f, 1f) * 255f + 0.5f).toInt().toByte()
    }

    private fun axis(buf: ByteArray, at: Int, v: Float) {
        val i = (v.coerceIn(-1f, 1f) * 32767f).toInt()
        buf[at] = (i and 0xFF).toByte()
        buf[at + 1] = ((i shr 8) and 0xFF).toByte()
    }

    fun consumer(buf: ByteArray, usage: Int) {
        buf[0] = (usage and 0xFF).toByte()
        buf[1] = ((usage shr 8) and 0xFF).toByte()
    }
}
