package io.github.tanukisms.agent

import java.lang.reflect.Member
import java.lang.reflect.Method

/**
 * JNI bridge registered by libtanukisms_zygisk.so via RegisterNatives.
 * Supports swapping [testDelegate] in JVM unit tests without loading native libraries.
 */
object NativeBridge {

    interface Delegate {
        fun hookMethod(target: Member, hooker: Any, callback: Method): Method?
        fun deoptimize(target: Member): Boolean
        fun companionExchange(cmd: Int, payloadJson: String): String?
    }

    @Volatile
    var testDelegate: Delegate? = null

    @JvmStatic
    external fun nativeHookMethod(target: Member, hooker: Any, callback: Method): Method?

    @JvmStatic
    external fun nativeDeoptimize(target: Member): Boolean

    @JvmStatic
    external fun nativeCompanionExchange(cmd: Int, payloadJson: String): String?

    fun hookMethod(target: Member, hooker: Any, callback: Method): Method? {
        val delegate = testDelegate
        return if (delegate != null) {
            delegate.hookMethod(target, hooker, callback)
        } else {
            nativeHookMethod(target, hooker, callback)
        }
    }

    fun deoptimize(target: Member): Boolean {
        val delegate = testDelegate
        return if (delegate != null) {
            delegate.deoptimize(target)
        } else {
            nativeDeoptimize(target)
        }
    }

    fun companionExchange(cmd: UShort, payloadJson: String): String? {
        val delegate = testDelegate
        return if (delegate != null) {
            delegate.companionExchange(cmd.toInt(), payloadJson)
        } else {
            nativeCompanionExchange(cmd.toInt(), payloadJson)
        }
    }
}
