package com.teslahub.app

/** A menu command is never toggled twice, even when Accessibility delivers stale events. */
class HeadunitMenuTransaction(val desiredOn: Boolean) {
    enum class Decision { COMPLETE, CLICK_ONCE, WAIT, INVALID }
    var initiallyOn: Boolean? = null
        private set
    var clicked = false
        private set
    val startedByThisRequest get() = desiredOn && initiallyOn == false && clicked
    fun observe(startPresent: Boolean, stopPresent: Boolean, freshMenu: Boolean): Decision {
        if (startPresent == stopPresent) return Decision.INVALID
        val on = stopPresent
        if (initiallyOn == null) initiallyOn = on
        if (clicked && !freshMenu) return Decision.WAIT
        if (on == desiredOn) return Decision.COMPLETE
        if (clicked) return Decision.WAIT
        clicked = true
        return Decision.CLICK_ONCE
    }
}

/** Only exact labels from known Android Auto layouts. Unknown locales stay manual. */
internal object HeadunitMenuLabels {
    const val PACKAGE = "com.google.android.projection.gearhead"
    private val start = setOf(
        "Iniciar serv. unid. principal", "Iniciar serv. unidade principal",
        "Iniciar servidor da unidade principal", "Start headunit server", "Start head unit server"
    )
    private val stop = setOf(
        "Parar serv. unidade principal", "Parar servidor da unidade principal",
        "Stop headunit server", "Stop head unit server"
    )
    private val more = setOf("Mais opções", "More options")
    private val markers = setOf(
        "Associar veículo", "Ajuda para estabelecer ligação", "Inicie o Android Auto automaticamente",
        "Personalize o Launcher", "Connect a car", "Connection help", "Start Android Auto automatically",
        "Customize launcher"
    )

    fun isStart(label: String?) = label in start
    fun isStop(label: String?) = label in stop
    fun isMore(description: String?) = description in more
    fun isLandingPage(labels: Sequence<String>) =
        labels.filter { it in markers }.distinct().take(2).count() == 2
}
