package com.android.internal.telephony;

import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.provider.ContactsContract;
import android.provider.Telephony;
import android.telephony.SmsMessage;
import android.util.Log;

/**
 * Lightweight Fail-Open bridge between AOSP InboundSmsHandler and
 * system_ext/priv-app TanukiSMS (content://io.github.tanukisms.telephony).
 */
public final class TanukiSmsBridge {

    private static final String TAG = "TanukiSmsBridge";
    private static final Uri PROVIDER_URI = Uri.parse("content://io.github.tanukisms.telephony");
    private static final String METHOD_EVALUATE = "evaluate";

    private TanukiSmsBridge() {
    }

    /**
     * Evaluates an incoming SMS_DELIVER_ACTION intent via TanukiSMS priv-app.
     *
     * @return true if InboundSmsHandler should block/drop the SMS, false to deliver normally.
     */
    public static boolean shouldBlockSms(Context context, Intent intent, int subId, int phoneId) {
        if (context == null || intent == null) {
            return false;
        }
        if (!Telephony.Sms.Intents.SMS_DELIVER_ACTION.equals(intent.getAction())) {
            return false;
        }

        final long token = Binder.clearCallingIdentity();
        try {
            SmsMessage[] messages = Telephony.Sms.Intents.getMessagesFromIntent(intent);
            if (messages == null || messages.length == 0) {
                return false;
            }

            String sender = "";
            StringBuilder bodyBuilder = new StringBuilder();
            long timestamp = System.currentTimeMillis();

            for (int i = 0; i < messages.length; i++) {
                SmsMessage msg = messages[i];
                if (msg == null) continue;
                if (i == 0) {
                    String orig = msg.getDisplayOriginatingAddress();
                    if (orig != null) sender = orig;
                    long ts = msg.getTimestampMillis();
                    if (ts > 0) timestamp = ts;
                }
                String part = msg.getDisplayMessageBody();
                if (part != null) {
                    bodyBuilder.append(part);
                }
            }

            boolean isContact = isPhoneNumberInContacts(context, sender);

            Bundle extras = new Bundle();
            extras.putString("sender", sender);
            extras.putString("body", bodyBuilder.toString());
            extras.putInt("subId", subId);
            extras.putInt("phoneId", phoneId);
            extras.putLong("timestamp", timestamp);
            extras.putBoolean("isContact", isContact);

            Bundle result = context.getContentResolver().call(
                    PROVIDER_URI,
                    METHOD_EVALUATE,
                    null,
                    extras
            );
            return result != null && result.getBoolean("shouldBlock", false);
        } catch (Throwable t) {
            // Fail-Open invariant: never drop SMS or crash com.android.phone
            Log.w(TAG, "TanukiSmsBridge fail-open on error", t);
            return false;
        } finally {
            Binder.restoreCallingIdentity(token);
        }
    }

    private static boolean isPhoneNumberInContacts(Context context, String sender) {
        if (sender == null || sender.isEmpty()) {
            return false;
        }
        Uri lookupUri = Uri.withAppendedPath(
                ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
                Uri.encode(sender)
        );
        try (Cursor cursor = context.getContentResolver().query(
                lookupUri,
                new String[]{ContactsContract.PhoneLookup._ID},
                null,
                null,
                null
        )) {
            return cursor != null && cursor.moveToFirst();
        } catch (Throwable t) {
            return false;
        }
    }
}
