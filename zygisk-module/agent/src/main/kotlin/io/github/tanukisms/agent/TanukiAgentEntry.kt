package io.github.tanukisms.agent

import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Telephony
import io.github.tanukisms.ipc.PingStatusRequest
import io.github.tanukisms.ipc.SmsEventDto
import io.github.tanukisms.ipc.SmsEventType
import io.github.tanukisms.rules.model.AutoInputMode
import io.github.tanukisms.rules.model.SmsDecision
import io.github.tanukisms.rules.model.SmsInput
import java.lang.reflect.Method
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Main entry point invoked inside com.android.phone by libtanukisms_zygisk.so.
 * Enforces strict Fail-Open: any unexpected Throwable falls through to original SMS delivery.
 */
object TanukiAgentEntry {

    private val initialized = AtomicBoolean(false)

    @Volatile
    internal var phoneContext: Context? = null

    internal var companionClient: CompanionClient = CompanionClient()
    internal var deduplicator: SmsEventDeduplicator = SmsEventDeduplicator()

    @JvmStatic
    fun init(classLoader: ClassLoader) {
        if (!initialized.compareAndSet(false, true)) return
        val hookedDetails = mutableListOf<String>()
        var hookOk = false

        try {
            val baseClass = classLoader.loadClass(InboundSmsReflector.INBOUND_SMS_HANDLER)
            hookOk = installHooksOnClass(baseClass, hookedDetails)

            // Samsung One UI adapter: also probe SemInboundSmsHandler if present
            val semClass = try {
                classLoader.loadClass(InboundSmsReflector.SEM_INBOUND_SMS_HANDLER)
            } catch (_: ClassNotFoundException) {
                null
            }
            if (semClass != null) {
                val semOk = installHooksOnClass(semClass, hookedDetails)
                hookOk = hookOk || semOk
            }
        } catch (t: Throwable) {
            hookedDetails.add("init_error:${t.javaClass.simpleName}")
        }

        // Report module health status to Companion
        companionClient.pingStatus(
            PingStatusRequest(
                sdkInt = safeSdkInt(),
                manufacturer = safeBuildField { Build.MANUFACTURER },
                model = safeBuildField { Build.MODEL },
                hookOk = hookOk,
                hookDetail = hookedDetails.joinToString(";").ifEmpty { "none" },
            ),
        )
    }

    private fun installHooksOnClass(clazz: Class<*>, details: MutableList<String>): Boolean {
        var anyDispatchHooked = false

        // Deoptimize processMessagePart to avoid Android 14~16 AOT inlining of dispatchIntent
        for (pmp in InboundSmsReflector.findProcessMessagePartMethods(clazz)) {
            NativeBridge.deoptimize(pmp)
        }

        // Hook constructors to capture Context
        val ctorCallback = ConstructorHooker::class.java.getDeclaredMethod("callback", Array<Any?>::class.java)
        for (ctor in InboundSmsReflector.findContextConstructors(clazz)) {
            val hooker = ConstructorHooker()
            val backup = NativeBridge.hookMethod(ctor, hooker, ctorCallback)
            if (backup != null) {
                hooker.backup = backup
                details.add("${clazz.simpleName}#<init>(${ctor.parameterCount})")
            }
        }

        // Hook dispatchIntent
        val dispatchCallback = DispatchIntentHooker::class.java.getDeclaredMethod("callback", Array<Any?>::class.java)
        for (method in InboundSmsReflector.findDispatchIntentMethods(clazz)) {
            val hooker = DispatchIntentHooker()
            val backup = NativeBridge.hookMethod(method, hooker, dispatchCallback)
            if (backup != null) {
                hooker.backup = backup
                anyDispatchHooked = true
                details.add("${clazz.simpleName}#dispatchIntent(${method.parameterCount})")
            }
        }

        return anyDispatchHooked
    }

    /**
     * Core SMS decision & action orchestrator. Package-internal for direct JVM unit testing.
     * Returns true if original dispatchIntent should be SUPPRESSED (SMS blocked), false to allow.
     */
    internal fun handleIncomingSms(
        sender: String,
        body: String,
        subId: Int,
        phoneId: Int,
        isContact: Boolean,
        timestamp: Long = System.currentTimeMillis(),
        onAbortSms: () -> Boolean,
    ): Boolean {
        return try {
            if (deduplicator.isDuplicate(sender, body, subId)) {
                return false
            }

            val engine = companionClient.getDecisionEngine()
            val decision = engine.evaluate(
                SmsInput(
                    sender = sender,
                    body = body,
                    subId = subId,
                    timestamp = timestamp,
                    isContact = isContact,
                ),
            )

            when (decision) {
                is SmsDecision.Pass,
                is SmsDecision.Allow -> false

                is SmsDecision.Block -> {
                    val event = SmsEventDto(
                        eventId = nextEventId(timestamp),
                        eventType = SmsEventType.BLOCKED,
                        timestamp = timestamp,
                        subId = subId,
                        phoneId = phoneId,
                        sender = sender,
                        body = body,
                        matchedRuleId = decision.matchedRule.id,
                        matchedRuleNote = decision.matchedRule.note,
                    )
                    // Persist FIRST, abort ONLY AFTER Companion ACK_OK (anti-message-loss invariant)
                    val ack = companionClient.reportEvent(event)
                    if (ack?.ok == true) {
                        onAbortSms()
                    } else {
                        false
                    }
                }

                is SmsDecision.OtpBlock -> {
                    val event = SmsEventDto(
                        eventId = nextEventId(timestamp),
                        eventType = SmsEventType.OTP_BLOCKED,
                        timestamp = timestamp,
                        subId = subId,
                        phoneId = phoneId,
                        sender = sender,
                        body = body,
                        matchedRuleId = decision.matchedBlockRule.id,
                        matchedRuleNote = decision.matchedBlockRule.note,
                        otpCode = decision.otp.code,
                        otpCompany = decision.otp.company,
                    )
                    val ack = companionClient.reportEvent(event)
                    if (ack?.ok == true) {
                        onAbortSms()
                    } else {
                        false
                    }
                }

                is SmsDecision.OtpAllow -> {
                    val shouldRootAutoInput = decision.actions.autoInput &&
                        (decision.actions.autoInputMode == AutoInputMode.ROOT_ONLY ||
                            decision.actions.autoInputMode == AutoInputMode.ROOT_THEN_ACCESSIBILITY)

                    val autoInputTriggered = if (shouldRootAutoInput) {
                        companionClient.requestAutoInput(
                            code = decision.otp.code,
                            delayMs = decision.actions.autoInputDelayMs,
                            intervalMs = decision.actions.autoInputIntervalMs,
                            autoEnter = decision.actions.autoEnter,
                        )?.ok == true
                    } else {
                        false
                    }

                    companionClient.reportEvent(
                        SmsEventDto(
                            eventId = nextEventId(timestamp),
                            eventType = SmsEventType.OTP_EXTRACTED,
                            timestamp = timestamp,
                            subId = subId,
                            phoneId = phoneId,
                            sender = sender,
                            body = body,
                            matchedRuleId = decision.matchedAllowRule?.id,
                            matchedRuleNote = decision.matchedAllowRule?.note,
                            otpCode = decision.otp.code,
                            otpCompany = decision.otp.company,
                            autoInputTriggered = autoInputTriggered,
                        ),
                    )
                    if (decision.actions.markAsRead || decision.actions.deleteSms) {
                        InboundSmsReflector.schedulePostOtpInboxAction(
                            context = phoneContext,
                            sender = sender,
                            body = body,
                            markAsRead = decision.actions.markAsRead,
                            deleteSms = decision.actions.deleteSms,
                        )
                    }
                    false
                }
            }
        } catch (_: Throwable) {
            // Fail-Open: never lose SMS or crash com.android.phone
            false
        }
    }

    private fun nextEventId(timestamp: Long): String {
        val suffix = UUID.randomUUID().toString().substring(0, 8)
        return "evt-$timestamp-$suffix"
    }

    private fun safeSdkInt(): Int = try {
        Build.VERSION.SDK_INT
    } catch (_: Throwable) {
        0
    }

    private fun safeBuildField(getter: () -> String?): String = try {
        getter().orEmpty()
    } catch (_: Throwable) {
        "unknown"
    }

    /** LSPlant hook callback wrapper for InboundSmsHandler constructors. */
    class ConstructorHooker {
        @Volatile
        var backup: Method? = null

        @Suppress("unused")
        fun callback(args: Array<Any?>): Any? {
            val thiz = args.firstOrNull()
            val realArgs = if (args.size > 1) args.copyOfRange(1, args.size) else emptyArray()
            val result = backup?.invoke(thiz, *realArgs)
            try {
                if (phoneContext == null) {
                    phoneContext = InboundSmsReflector.extractContextFromArgs(realArgs)
                }
            } catch (_: Throwable) {
                // Fail-Open
            }
            return result
        }
    }

    /** LSPlant hook callback wrapper for InboundSmsHandler.dispatchIntent. */
    class DispatchIntentHooker {
        @Volatile
        var backup: Method? = null

        @Suppress("unused")
        fun callback(args: Array<Any?>): Any? {
            val thiz = args.firstOrNull()
            val realArgs = if (args.size > 1) args.copyOfRange(1, args.size) else emptyArray()

            val suppressed = try {
                val intent = realArgs.getOrNull(0) as? Intent
                if (thiz != null && intent != null && Telephony.Sms.Intents.SMS_DELIVER_ACTION == intent.action) {
                    val parsed = InboundSmsReflector.parseSenderAndBody(intent)
                    if (parsed != null) {
                        val (sender, body) = parsed
                        val receiver = realArgs.getOrNull(4)
                        val subId = (realArgs.getOrNull(6) as? Int) ?: -1
                        val phoneId = InboundSmsReflector.extractPhoneId(thiz)
                        val isContact = InboundSmsReflector.isContact(phoneContext, sender)
                        handleIncomingSms(
                            sender = sender,
                            body = body,
                            subId = subId,
                            phoneId = phoneId,
                            isContact = isContact,
                            onAbortSms = {
                                receiver != null && InboundSmsReflector.finishBlockedSmsBroadcast(thiz, receiver)
                            },
                        )
                    } else {
                        false
                    }
                } else {
                    false
                }
            } catch (_: Throwable) {
                false
            }

            if (suppressed) {
                return null
            }
            return backup?.invoke(thiz, *realArgs)
        }
    }
}
