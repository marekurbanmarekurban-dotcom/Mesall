package cz.mesal.app

import android.app.Application
import cz.mesal.app.data.Repository

class MesalApp : Application() {
    val repo: Repository by lazy { Repository(this) }
}
