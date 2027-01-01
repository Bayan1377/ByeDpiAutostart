package ru.dsh.byediautostart

/** Стратегия ByeByeDPI, которая ведёт все видеосерверы YouTube на один рабочий адрес. Без Android API. */
object VideoRoute {
    private const val DOMAIN = "googlevideo.com"
    private const val MAX_LENGTH = 4_000
    private val ROUTED = Regex("-H :googlevideo\\.com -C tcp://[\\d.]+:443 .*? -An (.*)")
    private val IPV4 = Regex("\\d{1,3}(\\.\\d{1,3}){3}")

    /** Похоже на командную строку ByeByeDPI: одна строка, начинается с ключа. */
    fun isStrategy(value: String): Boolean =
        value.startsWith("-") && value.length in 2..MAX_LENGTH && value.none { it.isISOControl() }

    /** [base] — обычная стратегия: остальному трафику она остаётся без изменений. Нет адреса — только она. */
    fun strategy(base: String, ip: String): String {
        if (!isIp(ip)) return base
        // Для видео берём первую группу ключей: следующие («-A…») — запасные и зависят от порядка групп.
        val first = base.split(' ').filter { it.isNotEmpty() }
            .takeWhile { !it.startsWith("-A") && !it.startsWith("--auto") }.joinToString(" ")
        return "-H :$DOMAIN -C tcp://$ip:443 $first -An $base"
    }

    /** Обратное к [strategy]: обычная стратегия без нашего адреса. Чужую возвращает как есть. */
    fun base(strategy: String): String = (ROUTED.matchEntire(strategy)?.groupValues?.get(1) ?: strategy).trim()

    /** «1.2.3.4 => площадка (1.2.3.0/24)» → имена серверов площадки, которую Google назначил этой сети. */
    fun hosts(mapping: String): List<String> {
        val site = Regex("=>\\s*([a-z0-9-]{3,40})(?=\\s|$)").find(mapping)?.groupValues?.get(1) ?: return emptyList()
        return (1..4).map { "rr$it---$site.$DOMAIN" }
    }

    fun isIp(value: String): Boolean = IPV4.matches(value) && value.split('.').all { it.toInt() <= 255 }
}
