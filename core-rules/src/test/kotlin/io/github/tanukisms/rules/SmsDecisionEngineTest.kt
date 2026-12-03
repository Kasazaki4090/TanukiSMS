package io.github.tanukisms.rules

import io.github.tanukisms.rules.codec.RuleCodec
import io.github.tanukisms.rules.engine.SafeRegexMatcher
import io.github.tanukisms.rules.engine.SmsDecisionEngine
import io.github.tanukisms.rules.model.FilterAction
import io.github.tanukisms.rules.model.FilterRule
import io.github.tanukisms.rules.model.MatchMode
import io.github.tanukisms.rules.model.OtpRule
import io.github.tanukisms.rules.model.PatternSpec
import io.github.tanukisms.rules.model.RulesSnapshot
import io.github.tanukisms.rules.model.SmsDecision
import io.github.tanukisms.rules.model.SmsInput
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

class SmsDecisionEngineTest {

    private fun loadDefaultPreset(): RulesSnapshot {
        val presetFile = File("../Docs_and_Specs/default_rules_preset.json")
        assertTrue(presetFile.exists(), "Expected preset file at ${presetFile.absolutePath}")
        return RuleCodec.decodeSnapshot(presetFile.readText(Charsets.UTF_8))
    }

    @Test
    fun `default preset JSON round-trips cleanly`() {
        val snapshot = loadDefaultPreset()
        assertEquals(1, snapshot.schemaVersion)
        assertEquals(9, snapshot.filters.size)
        val reencoded = RuleCodec.encodeSnapshot(snapshot)
        val decoded = RuleCodec.decodeSnapshot(reencoded)
        assertEquals(snapshot, decoded)
    }

    @Test
    fun `extracts Chinese, Traditional, English, and Japanese OTPs and protects them from blacklist`() {
        val engine = SmsDecisionEngine(loadDefaultPreset())

        val cases = listOf(
            Triple("10690123456", "【支付宝】您的验证码是839201，5分钟内有效，回T退订。", "839201"),
            Triple("95588", "【工商银行】您正在登录手机银行，动态密码为492018，切勿泄露。详情见icbc.com.cn", "492018"),
            Triple("10698888", "【銀行】您的動態驗證碼為 774123，請於3分鐘內輸入。", "774123"),
            Triple("+14155550199", "[Google] G-582910 is your Google verification code.", "582910"),
            Triple("+447700900123", "Your Amazon OTP is 491022. Do not share this code with anyone.", "491022"),
            Triple("+818012345678", "【楽天】認証コードは 903412 です。有効期限は10分です。", "903412"),
            Triple("10691111", "【Steam】登录令牌验证码：AB12C，请勿转发。", "AB12C"),
            Triple("10692222", "【某App】2026年登录验证码：3849，有效期5分钟。", "3849"),
        )

        for ((sender, body, expectedCode) in cases) {
            val decision = engine.evaluate(SmsInput(sender = sender, body = body))
            val otpAllow = assertInstanceOf(
                SmsDecision.OtpAllow::class.java,
                decision,
                "Expected OtpAllow for sender=$sender body=$body, got $decision",
            )
            assertEquals(expectedCode, otpAllow.otp.code, "Wrong OTP for body=$body")
            assertFalse(otpAllow.shouldBlock)
        }
    }

    @Test
    fun `custom OTP rule overrides general extractor`() {
        val base = loadDefaultPreset()
        val snapshot = base.copy(
            otpConfig = base.otpConfig.copy(
                customRules = listOf(
                    OtpRule(
                        id = "custom-tanuki",
                        company = "狸猫科技",
                        codeKeyword = "专属口令",
                        codeRegex = "TK-(\\d{6})",
                    ),
                ),
            ),
        )
        val engine = SmsDecisionEngine(snapshot)
        val decision = engine.evaluate(
            SmsInput(
                sender = "10690000",
                body = "【狸猫科技】您的专属口令为 TK-654321，请尽快使用。",
            ),
        )
        val otpAllow = assertInstanceOf(SmsDecision.OtpAllow::class.java, decision)
        assertEquals("654321", otpAllow.otp.code)
        assertEquals("狸猫科技", otpAllow.otp.company)
        assertEquals("custom-tanuki", otpAllow.otp.matchedCustomRuleId)
    }

    @Test
    fun `allows real bank transactions even with website links, but blocks bank loan ads`() {
        val engine = SmsDecisionEngine(loadDefaultPreset())

        val realBankNotices = listOf(
            "95555" to "您尾号8848的信用卡于12月01日消费58.50元，余额12345.00元。详询cmbchina.com",
            "95588" to "您尾号1024账户12月01日转入收入5000.00元，当前余额20000元，回T退订。",
            "95533" to "您的信用卡本期账单已出账，最低还款500元，还款日12月20日。",
            "95599" to "您尾号6612银行卡代扣成功89.00元，详询abchina.com.cn",
        )
        for ((sender, body) in realBankNotices) {
            val d = engine.evaluate(SmsInput(sender, body))
            assertFalse(d.shouldBlock, "Real bank notice was wrongly blocked: $body -> $d")
        }

        val bankLoanAds = listOf(
            "95555" to "【招商银行】您有30万e招贷预授信额度待领取，年化利率3.2%起，点击申请，回T退订。",
            "95588" to "【工商银行】恭喜获得备用金临时额度50000元，立即办理账单分期享免息券，回TD退订。",
            "10690999" to "【某消金】您的20万信用贷可借额度已审批，极速放款，回复T退订。",
        )
        for ((sender, body) in bankLoanAds) {
            val d = engine.evaluate(SmsInput(sender, body))
            assertTrue(d.shouldBlock, "Bank loan ad should be blocked: $body -> $d")
        }
    }

    @Test
    fun `allows courier, travel, and utility notices`() {
        val engine = SmsDecisionEngine(loadDefaultPreset())

        val goodMessages = listOf(
            "10693333" to "【菜鸟驿站】您的包裹已到达，请凭取件码8-2-1043自提。",
            "10694444" to "【丰巢】您的顺丰快件已投递至小区快递柜，详询fcbox.com",
            "95530" to "【东航】您预订的MU5101航班登机口变更为B12，请提前前往候机。",
            "95598" to "【国家电网】您的电费缴费通知：本月待缴120元，避免停电请及时处理。",
            "10695555" to "【高德酒店】您的订单支付成功，电子发票已发送。",
        )
        for ((sender, body) in goodMessages) {
            val d = engine.evaluate(SmsInput(sender, body))
            assertFalse(d.shouldBlock, "Expected allow for: $body -> $d")
        }
    }

    @Test
    fun `blocks WeChat V abbreviations precisely while allowing normal English words`() {
        val engine = SmsDecisionEngine(loadDefaultPreset())

        val wechatSpam = listOf(
            "13800138000" to "兼职日结300，详情加V13812345678",
            "13900139000" to "内部渠道，+v领取资料",
            "13700137000" to "有问题联系我v号88888",
            "13600136000" to "加 V 信咨询详情",
            "13500135000" to "联系客服 V: 999888",
        )
        for ((sender, body) in wechatSpam) {
            val d = engine.evaluate(SmsInput(sender, body))
            assertTrue(d.shouldBlock, "WeChat V spam should be blocked: $body -> $d")
        }

        val normalEnglish = listOf(
            "13800138001" to "Your VISA card service is active.",
            "13800138002" to "VIP event starts tomorrow evening.",
            "13800138003" to "Firmware v2.0 update installed, 5V power ok.",
            "13800138004" to "Delivery driver arrived at lobby.",
        )
        for ((sender, body) in normalEnglish) {
            val d = engine.evaluate(SmsInput(sender, body))
            assertFalse(d.shouldBlock, "Normal English SMS should NOT be blocked: $body -> $d")
        }
    }

    @Test
    fun `blocks 106 marketing, 10001 promo, 10016 wildcard, and foreign numbers`() {
        val engine = SmsDecisionEngine(loadDefaultPreset())

        val spamCases = listOf(
            "10690123456" to "【某商城】双十一大促全场五折，回T退订",
            "10001" to "【中国电信】限时抢购流量包仅需19元！",
            "1069010016" to "【中国联通】老用户专享套餐升级提醒",
            "10016" to "【中国联通】本月专属福利",
            "+18005550199" to "Win a free prize today!",
            "0085212345678" to "澳門賭場在線發牌",
            "13800001111" to "反诈宣传公益短信，强化网络安全意识",
        )
        for ((sender, body) in spamCases) {
            val d = engine.evaluate(SmsInput(sender, body))
            assertTrue(d.shouldBlock, "Spam should be blocked: sender=$sender body=$body -> $d")
        }
    }

    @Test
    fun `contact whitelist exempts from blacklist while still extracting OTP`() {
        val engine = SmsDecisionEngine(loadDefaultPreset())

        val normalFromContact = engine.evaluate(
            SmsInput(
                sender = "13800138000",
                body = "我换了个新微信号，加V聊一下",
                isContact = true,
            ),
        )
        assertFalse(normalFromContact.shouldBlock)
        assertInstanceOf(SmsDecision.Allow::class.java, normalFromContact)

        val otpFromContact = engine.evaluate(
            SmsInput(
                sender = "13800138000",
                body = "帮我收下验证码 661122",
                isContact = true,
            ),
        )
        val otpAllow = assertInstanceOf(SmsDecision.OtpAllow::class.java, otpFromContact)
        assertEquals("661122", otpAllow.otp.code)
    }

    @Test
    fun `global kill-switch passes everything`() {
        val base = loadDefaultPreset()
        val disabled = base.copy(settings = base.settings.copy(enabled = false))
        val engine = SmsDecisionEngine(disabled)
        val d = engine.evaluate(SmsInput("10016", "公益短信加V退订"))
        assertInstanceOf(SmsDecision.Pass::class.java, d)
        assertFalse(d.shouldBlock)
    }

    @Test
    fun `invalid regex and ReDoS backtracking fail open safely`() {
        val snapshot = RulesSnapshot(
            filters = listOf(
                FilterRule(
                    id = "broken-regex",
                    action = FilterAction.BLOCK,
                    body = PatternSpec(mode = MatchMode.REGEX, pattern = "[unclosed(group"),
                ),
                FilterRule(
                    id = "evil-redos",
                    action = FilterAction.BLOCK,
                    body = PatternSpec(mode = MatchMode.REGEX, pattern = "^(a+)+$"),
                ),
            ),
        )
        val engine = SmsDecisionEngine(snapshot, regexTimeoutMs = 20L)
        val evilInput = "a".repeat(40) + "!"
        val startMs = System.currentTimeMillis()
        val decision = engine.evaluate(SmsInput("10690000", evilInput))
        val elapsedMs = System.currentTimeMillis() - startMs

        assertFalse(decision.shouldBlock, "Broken/ReDoS rules must fail open")
        assertTrue(elapsedMs < 500L, "ReDoS protection took too long: ${elapsedMs}ms")
    }

    @Test
    fun `imports NekoSMS v3 backup and XposedSmsCode rules`() {
        val nekoV3Sample = """
            {
              "version": 3,
              "filters": [
                {
                  "action": "allow",
                  "body": { "mode": "regex", "pattern": "验证码|code", "case_sensitive": false }
                },
                {
                  "action": "block",
                  "sender": { "mode": "contains", "pattern": "*10016", "case_sensitive": false }
                },
                {
                  "action": "block",
                  "sender": { "mode": "regex", "pattern": "^0?106.*${'$'}", "case_sensitive": false },
                  "body": { "mode": "regex", "pattern": "退订|回T", "case_sensitive": false }
                }
              ]
            }
        """.trimIndent()
        val imported = RuleCodec.importNekoSmsV3(nekoV3Sample, autoFixLeadingWildcard = true)
        assertEquals(3, imported.size)
        assertEquals(1, imported.count { it.action == FilterAction.ALLOW })
        assertEquals(2, imported.count { it.action == FilterAction.BLOCK })
        assertEquals(MatchMode.WILDCARD, imported[1].sender?.mode)

        val xscJson = """
            [
              {"company": "招商银行", "codeKeyword": "验证码", "codeRegex": "\\d{6}"},
              {"company": "", "codeKeyword": "", "codeRegex": ""}
            ]
        """.trimIndent()
        val otpRules = RuleCodec.importXposedSmsCodeRules(xscJson)
        assertEquals(1, otpRules.size)
        assertEquals("招商银行", otpRules[0].company)

        assertTrue(SafeRegexMatcher.wildcardToRegex("*10016").startsWith("^.*10016"))
    }
}
