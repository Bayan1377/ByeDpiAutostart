package ru.dsh.byediautostart

/**
 * Ищет новые рекламные серверы: какие имена VK Видео спросило прямо перед проскочившей рекламой.
 * Без Android API — проверяется автотестами. Имена, нужные самому видео, не трогает никогда.
 */
class AdLearner(
    clean: Set<String> = emptySet(),
    learned: Set<String> = emptySet(),
    /** Закрытые перед прошлым выключением и ещё не проверенные просмотром. */
    unproven: Set<String> = emptySet(),
    /** Сколько видео с ними уже проиграло. */
    provenMs: Long = 0L,
    now: Long = 0L,
) {

    private val asked = LinkedHashMap<String, Long>()
    private val suspects = HashMap<String, Int>()
    private var adUntil = 0L
    private var learnedAt = now - provenMs

    /** Имена, которые спрашивают и без рекламы. */
    var clean = clean
        private set

    /** Найденные рекламные серверы. */
    var learned = learned
        private set

    /** Закрытые последними: пока видео с ними не проиграло [UNDO_MS], их ещё можно открыть обратно. */
    var unproven = unproven
        private set

    @Synchronized
    fun provenMs(now: Long) = if (unproven.isEmpty()) 0L else now - learnedAt

    @Synchronized
    fun isBlocked(name: String) = name in learned

    @Synchronized
    fun onAsked(name: String, now: Long) {
        if (isProtected(name) || name in learned || name in clean) return
        asked[name] = now
    }

    /** На экране началась реклама. Возвращает имена, которые теперь закрыты. */
    @Synchronized
    fun onAd(now: Long): Set<String> {
        settle(now)
        val before = asked.keys.toList()
        asked.clear()
        val found = before.filter { name ->
            val times = (suspects[name] ?: 0) + 1
            suspects[name] = times
            // Говорящее имя закрываем сразу, остальные — когда совпадут с рекламой второй раз.
            looksLikeAd(name) || times >= 2
        }.toSet()
        if (found.isNotEmpty()) {
            learned = (learned + found).toList().takeLast(MAX_LEARNED).toSet()
            unproven = unproven + found
            learnedAt = now
        }
        return found
    }

    /** Реклама ещё идёт: спрошенное сейчас относится к ней, а не к обычной работе. */
    @Synchronized
    fun onAdGoesOn(now: Long) {
        adUntil = now + AFTER_AD_MS
        asked.clear()
    }

    /** Имена, за которыми реклама не последовала, — обычные. */
    @Synchronized
    fun settle(now: Long): Boolean {
        val proven = unproven.isNotEmpty() && now - learnedAt > UNDO_MS
        if (proven) unproven = emptySet()
        return settleAsked(now) || proven
    }

    private fun settleAsked(now: Long): Boolean {
        if (now < adUntil) return false
        val old = asked.filterValues { now - it > WINDOW_MS }.keys.toList()
        if (old.isEmpty()) return false
        old.forEach { asked.remove(it) }
        val usual = old.filterNot { looksLikeAd(it) }
        suspects.keys.removeAll(usual.toSet())
        clean = (clean + usual).toList().takeLast(MAX_CLEAN).toSet()
        return usual.isNotEmpty()
    }

    /** Видео не играет. Если недавно закрыли новый адрес, открываем его и больше не трогаем. */
    @Synchronized
    fun onBroken(now: Long): Set<String> {
        if (unproven.isEmpty() || now - learnedAt > UNDO_MS) return emptySet()
        val undone = unproven
        learned = learned - undone
        clean = clean + undone
        unproven = emptySet()
        return undone
    }

    companion object {
        /** Адреса рекламы VK Видео спрашивает при открытии ролика, а показывает её примерно через минуту. */
        private const val WINDOW_MS = 90_000L
        private const val AFTER_AD_MS = 5_000L
        private const val UNDO_MS = 180_000L
        private const val MAX_LEARNED = 50
        private const val MAX_CLEAN = 300

        /** Серверы самого VK Видео и общие службы телефона: без них видео и вход не работают. */
        private val PROTECTED = listOf(
            "vk.com", "vk.ru", "vk.me", "vk.cc", "vk.company", "vkvideo.ru", "vkuser.net", "vkuserphoto.ru",
            "vkuservideo.ru", "vkuservideo.net", "vkuserlive.net", "userapi.com", "vk-cdn.net", "vk-cdn.me",
            "okcdn.ru", "mycdn.me", "ok.ru", "cdn-vk.ru", "rustore.ru", "google.com", "googleapis.com", "gstatic.com",
            "googlevideo.com", "youtube.com", "vk-apps.com", "vkforms.ru", "vkplay.ru", "vk.link",
        )
        private val AD_LABEL = Regex("(ad|ads|adv|adriver|rtb|dsp|[a-z]*(adx|adfox|adserver|advert|banners?|reklama))\\d*([-_].*)?")

        fun isProtected(name: String) =
            '.' !in name || PROTECTED.any { name == it || name.endsWith(".$it") }

        fun looksLikeAd(name: String) = name.split('.').any { AD_LABEL.matches(it) }

        /** «Пропустить через 5» нажимать рано: ждём надпись без цифр. */
        fun canSkip(texts: List<String>) =
            texts.any { it.contains("Пропустить", true) || it.contains("Skip", true) } &&
                texts.none { t -> t.any(Char::isDigit) }
    }
}
