package com.gianlucacelante.midipiano.practice

/**
 * Come vanno i salti di un brano: per ognuno, quanti giri si sono fatti sul suo passaggio e quanti puliti.
 * Solo informativo (nessun obiettivo). Si salva come testo semplice «id=giri/puliti;id=giri/puliti». Logica pura.
 */
data class JumpStats(val byId: Map<String, Pair<Int, Int>> = emptyMap()) {
    fun attempts(id: String) = byId[id]?.first ?: 0
    fun clean(id: String) = byId[id]?.second ?: 0

    fun add(id: String, attempts: Int, clean: Int): JumpStats {
        if (attempts <= 0 && clean <= 0) return this
        val (a, c) = byId[id] ?: (0 to 0)
        val na = a + attempts.coerceAtLeast(0)
        return JumpStats(byId + (id to (na to minOf(na, c + clean.coerceAtLeast(0)))))
    }

    fun encode(): String = byId.entries.joinToString(";") { (id, v) -> "$id=${v.first}/${v.second}" }

    companion object {
        fun decode(text: String): JumpStats {
            val map = LinkedHashMap<String, Pair<Int, Int>>()
            for (part in text.split(';')) {
                val eq = part.lastIndexOf('=')
                if (eq <= 0) continue
                val nums = part.substring(eq + 1).split('/')
                val a = nums.getOrNull(0)?.toIntOrNull() ?: continue
                val c = nums.getOrNull(1)?.toIntOrNull() ?: continue
                map[part.substring(0, eq)] = a to c
            }
            return JumpStats(map)
        }
    }
}
