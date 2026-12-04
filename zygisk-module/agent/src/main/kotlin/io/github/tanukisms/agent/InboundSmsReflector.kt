package io.github.tanukisms.agent

import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Binder
import android.provider.ContactsContract
import android.provider.Telephony
import java.lang.reflect.Constructor
import java.lang.reflect.Method

/**
 * Reflection adapter for Android 11~16 InboundSmsHandler (AOSP / Pixel / Sony / Samsung One UI).
 * Matches Docs_and_Specs/HOOK_TARGETS.md without hardcoding fragile single-version signatures.
 */
object InboundSmsReflector {
    const val TELEPHONY_PKG = "com.android.internal.telephony"
    const val INBOUND_SMS_HANDLER = "$TELEPHONY_PKG.InboundSmsHandler"
    const val SEM_INBOUND_SMS_HANDLER = "$TELEPHONY_PKG.SemInboundSmsHandler"

    private const val MARK_DELETED = 2
    private const val EVENT_BROADCAST_COMPLETE = 3

    fun findContextConstructors(clazz: Class<*>): List<Constructor<*>> {
        return clazz.declaredConstructors.filter { ctor ->
            ctor.parameterTypes.any { Context::class.java.isAssignableFrom(it) }
        }
    }

    fun findDispatchIntentMethods(clazz: Class<*>): List<Method> {
        return clazz.declaredMethods.filter { m ->
            m.name == "dispatchIntent" &&
                m.parameterCount >= 7 &&
                m.parameterTypes[0] == Intent::class.java &&
                BroadcastReceiver::class.java.isAssignableFrom(m.parameterTypes[4])
        }
    }

    fun findProcessMessagePartMethods(clazz: Class<*>): List<Method> {
        return clazz.declaredMethods.filter { it.name == "processMessagePart" }
    }

    fun extractContextFromArgs(args: Array<out Any?>): Context? {
        return args.firstOrNull { it is Context } as? Context
    }

    fun extractPhoneId(inboundSmsHandler: Any): Int {
        return try {
            val phoneField = findFieldRecursive(inboundSmsHandler.javaClass, "mPhone") ?: return -1
            phoneField.isAccessible = true
            val phone = phoneField.get(inboundSmsHandler) ?: return -1
            val getPhoneId = phone.javaClass.getMethod("getPhoneId")
            (getPhoneId.invoke(phone) as? Int) ?: -1
        } catch (_: Throwable) {
            -1
        }
    }

    fun parseSenderAndBody(intent: Intent): Pair<String, String>? {
        return try {
            val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent)
            if (messages.isNullOrEmpty()) return null
            val sender = messages[0]?.displayOriginatingAddress
                ?: messages[0]?.originatingAddress
                ?: ""
            val body = buildString {
                for (msg in messages) {
                    val part = msg?.displayMessageBody ?: msg?.messageBody
                    if (!part.isNullOrEmpty()) append(part)
                }
            }
            sender to body
        } catch (_: Throwable) {
            null
        }
    }

    fun isContact(context: Context?, sender: String): Boolean {
        if (context == null || sender.isBlank()) return false
        return try {
            val uri = Uri.withAppendedPath(
                ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
                Uri.encode(sender),
            )
            context.contentResolver.query(
                uri,
                arrayOf(ContactsContract.PhoneLookup._ID),
                null,
                null,
                null,
            )?.use { cursor ->
                cursor.moveToFirst()
            } ?: false
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * Safely aborts SMS broadcast in InboundSmsHandler:
     * 1. Clears Binder calling identity
     * 2. Calls deleteFromRawTable(mDeleteWhere, mDeleteWhereArgs, MARK_DELETED = 2)
     * 3. Sends EVENT_BROADCAST_COMPLETE (3) so state machine leaves DeliveringState
     */
    fun finishBlockedSmsBroadcast(inboundSmsHandler: Any, smsReceiver: Any): Boolean {
        return try {
            val whereField = findFieldRecursive(smsReceiver.javaClass, "mDeleteWhere") ?: return false
            val argsField = findFieldRecursive(smsReceiver.javaClass, "mDeleteWhereArgs") ?: return false
            whereField.isAccessible = true
            argsField.isAccessible = true
            val deleteWhere = whereField.get(smsReceiver) as? String
            val deleteWhereArgs = argsField.get(smsReceiver) as? Array<*>

            val deleteMethod = findDeclaredMethodRecursive(
                inboundSmsHandler.javaClass,
                "deleteFromRawTable",
                String::class.java,
                Array<String>::class.java,
                Int::class.javaPrimitiveType!!,
            ) ?: return false
            deleteMethod.isAccessible = true

            val token = Binder.clearCallingIdentity()
            try {
                deleteMethod.invoke(inboundSmsHandler, deleteWhere, deleteWhereArgs, MARK_DELETED)
            } finally {
                Binder.restoreCallingIdentity(token)
            }

            val sendMsg = findMethodRecursive(
                inboundSmsHandler.javaClass,
                "sendMessage",
                Int::class.javaPrimitiveType!!,
            ) ?: return false
            sendMsg.isAccessible = true
            sendMsg.invoke(inboundSmsHandler, EVENT_BROADCAST_COMPLETE)
            true
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * Schedules delayed mark-as-read or deletion of an allowed OTP SMS in content://sms/inbox
     * after the default SMS app finishes persisting it.
     */
    fun schedulePostOtpInboxAction(
        context: Context?,
        sender: String,
        body: String,
        markAsRead: Boolean,
        deleteSms: Boolean,
    ) {
        if (context == null || (!markAsRead && !deleteSms)) return
        val appCtx = try {
            context.applicationContext ?: context
        } catch (_: Throwable) {
            context
        }
        val worker = Thread(
            {
                try {
                    Thread.sleep(3000L)
                    val token = Binder.clearCallingIdentity()
                    try {
                        val inboxUri = Uri.parse("content://sms/inbox")
                        val resolver = appCtx.contentResolver
                        val minDate = System.currentTimeMillis() - 60_000L
                        val targetId = resolver.query(
                            inboxUri,
                            arrayOf("_id", "address", "body"),
                            "date >= ?",
                            arrayOf(minDate.toString()),
                            "date DESC",
                        )?.use { cursor ->
                            var matchedId: String? = null
                            while (cursor.moveToNext()) {
                                val rowBody = cursor.getString(2) ?: ""
                                val rowAddr = cursor.getString(1) ?: ""
                                if (rowBody == body && (sender.isBlank() || rowAddr.contains(sender) || sender.contains(rowAddr))) {
                                    matchedId = cursor.getString(0)
                                    break
                                }
                            }
                            matchedId
                        } ?: return@Thread

                        if (deleteSms) {
                            resolver.delete(inboxUri, "_id = ?", arrayOf(targetId))
                        } else if (markAsRead) {
                            val values = ContentValues().apply {
                                put("read", 1)
                                put("seen", 1)
                            }
                            resolver.update(inboxUri, values, "_id = ?", arrayOf(targetId))
                        }
                    } finally {
                        Binder.restoreCallingIdentity(token)
                    }
                } catch (_: Throwable) {
                    // Fail-Open: never crash com.android.phone
                }
            },
            "TanukiOtpInboxAction",
        )
        worker.isDaemon = true
        worker.start()
    }

    private fun findFieldRecursive(clazz: Class<*>, name: String): java.lang.reflect.Field? {
        var cur: Class<*>? = clazz
        while (cur != null) {
            try {
                return cur.getDeclaredField(name)
            } catch (_: NoSuchFieldException) {
                cur = cur.superclass
            }
        }
        return null
    }

    private fun findDeclaredMethodRecursive(clazz: Class<*>, name: String, vararg params: Class<*>): Method? {
        var cur: Class<*>? = clazz
        while (cur != null) {
            try {
                return cur.getDeclaredMethod(name, *params)
            } catch (_: NoSuchMethodException) {
                cur = cur.superclass
            }
        }
        return null
    }

    private fun findMethodRecursive(clazz: Class<*>, name: String, vararg params: Class<*>): Method? {
        return try {
            clazz.getMethod(name, *params)
        } catch (_: NoSuchMethodException) {
            findDeclaredMethodRecursive(clazz, name, *params)
        }
    }
}
