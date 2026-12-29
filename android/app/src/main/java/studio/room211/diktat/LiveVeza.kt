package studio.room211.diktat

/**
 * Trenutna veza jednog diktata. Svaki diktat ima svoju, da kraj prethodnog ne
 * dira nov (1.119).
 *
 * `prekini` je za otkaz i za vezu koja je stala, NE za obican Stop: posle njega
 * se nova veza za isti diktat vise ne otvara.
 */
class LiveVeza {
    private var ws: WSock? = null
    private var prekinuta = false

    @Synchronized
    fun postavi(nova: WSock) {
        ws = nova
        if (prekinuta) nova.abort()
    }

    @Synchronized
    fun skloni(stara: WSock) {
        if (ws === stara) ws = null
    }

    @Synchronized
    fun prekini() {
        prekinuta = true
        ws?.abort()
    }
}
