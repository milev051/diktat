package studio.room211.diktat

import android.service.quicksettings.TileService

/** Rezervni okidac: plocica u brzim podesavanjima radi isto sto i bocni taster. */
class DiktatTileService : TileService() {
    override fun onClick() {
        Pokretanje.posalji(this, DictationService.ACTION_TOGGLE)
    }
}
