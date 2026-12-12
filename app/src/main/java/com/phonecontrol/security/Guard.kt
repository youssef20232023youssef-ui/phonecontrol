package com.phonecontrol.security

import java.util.concurrent.ConcurrentHashMap

/** Sliding-window limiter: max [limit] events per [windowMs] per key. */
class RateLimiter(private val limit: Int, private val windowMs: Long) {
    private val hits = ConcurrentHashMap<String, ArrayDeque<Long>>()
    fun allow(key: String): Boolean {
        val now = System.currentTimeMillis()
        val q = hits.getOrPut(key) { ArrayDeque() }
        synchronized(q) {
            while (q.isNotEmpty() && now - q.first() > windowMs) q.removeFirst()
            if (q.size >= limit) return false
            q.addLast(now); return true
        }
    }
    fun count(key: String): Int { val q = hits[key] ?: return 0; synchronized(q) { val now = System.currentTimeMillis(); return q.count { now - it <= windowMs } } }
    fun record(key: String) { allow(key) }
}

object Guard {
    val toolLimiter = RateLimiter(10, 1000)         // ≤ 10 actions / second / client
    val badAuthLimiter = RateLimiter(10, 60_000)    // wrong-token attempts per IP

    private val sensitiveLabel = Regex(
        "(?i)\\b(pay|pay now|buy|buy now|purchase|checkout|place order|order now|confirm payment|delete|remove account|uninstall|send|transfer|erase|factory reset|sign out|log out|allow|grant|install)\\b" +
            "|ادفع|دفع|شراء|اشتري|اشتر|حذف|مسح|إرسال|ارسال|أرسل|ارسل|تحويل|تأكيد الدفع|تأكيد الطلب|إلغاء التثبيت|إزالة|تثبيت|سماح|السماح|منح|تسجيل الخروج"
    )
    private val sensitivePackage = Regex("(?i)(permissioncontroller|packageinstaller|\\.pay\\b|wallet|paypal|vodafonecash|fawry|instapay)")
    private val otp = Regex("^\\s*\\d{4,8}\\s*$")

    fun labelIsSensitive(label: String) = label.isNotBlank() && sensitiveLabel.containsMatchIn(label)
    fun packageIsSensitive(pkg: String) = pkg.isNotBlank() && sensitivePackage.containsMatchIn(pkg)

    /** Passwords / one-time codes never reach the bubble or the log. */
    fun redact(text: String, isPassword: Boolean = false): String = if (isPassword || otp.matches(text)) "•••" else text

    private val blockedShell = listOf(
        Regex("\\brm\\s+(-[a-zA-Z]*\\s+)*(/|/data|/system|/sdcard|/storage)(\\s|$)"), Regex("\\b(reboot|shutdown|poweroff)\\b"),
        Regex("\\bmkfs\\b"), Regex("\\bdd\\s+if="), Regex("\\bsu\\b"), Regex("\\bpm\\s+(uninstall|clear|disable)\\b"),
        Regex("\\bsetprop\\b"), Regex("\\bwipe\\b"), Regex("\\bformat\\b"), Regex("\\bsettings\\s+put\\s+(secure|global)\\b"),
        Regex("\\bcmd\\s+lock_settings\\b"), Regex(":\\(\\)\\s*\\{"), Regex("\\bcurl\\b.*\\|\\s*(sh|bash)"), Regex("\\bwget\\b.*\\|\\s*(sh|bash)")
    )
    fun shellBlocked(cmd: String): String? = blockedShell.firstOrNull { it.containsMatchIn(cmd) }?.let { "Command matches the blocked pattern ${it.pattern}" }
}
