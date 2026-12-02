package pe.kucho.app.data.local.db

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

data class AccionPendienteSync(
    val idLocal: String,
    val tipo: String, // OFERTAR_TECNICO, CONTRAOFERTAR_CLIENTE, ACEPTAR_NEGOCIACION, RECHAZAR_NEGOCIACION, ACEPTAR_SOLICITUD
    val targetId: String,
    val monto: Double?,
    val fechaCreacion: String
)

/**
 * DAO para la cola Outbox de acciones offline (ofertas, contraofertas, aceptaciones)
 * y caché clave-valor JSON para entidades auxiliares (perfil técnico, billetera, negociaciones, trabajos).
 */
class AccionPendienteDao(private val dbHelper: KuchoDbHelper) {
    private val gson = Gson()

    fun enqueue(tipo: String, targetId: String, monto: Double? = null): AccionPendienteSync {
        val db = dbHelper.writableDatabase
        val idLocal = "ACT-" + UUID.randomUUID().toString().take(8)
        val fecha = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.getDefault()).format(Date())
        val cv = ContentValues().apply {
            put("idLocal", idLocal)
            put("tipo", tipo)
            put("targetId", targetId)
            if (monto != null) put("monto", monto) else putNull("monto")
            put("fechaCreacion", fecha)
        }
        db.insertWithOnConflict("acciones_pendientes_sync", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        return AccionPendienteSync(idLocal, tipo, targetId, monto, fecha)
    }

    fun obtenerPendientes(): List<AccionPendienteSync> {
        val lista = mutableListOf<AccionPendienteSync>()
        val db = dbHelper.readableDatabase
        val cursor = db.rawQuery("SELECT * FROM acciones_pendientes_sync ORDER BY fechaCreacion ASC", null)
        cursor.use { c ->
            while (c.moveToNext()) {
                val montoIdx = c.getColumnIndexOrThrow("monto")
                lista.add(
                    AccionPendienteSync(
                        idLocal = c.getString(c.getColumnIndexOrThrow("idLocal")),
                        tipo = c.getString(c.getColumnIndexOrThrow("tipo")),
                        targetId = c.getString(c.getColumnIndexOrThrow("targetId")),
                        monto = if (c.isNull(montoIdx)) null else c.getDouble(montoIdx),
                        fechaCreacion = c.getString(c.getColumnIndexOrThrow("fechaCreacion"))
                    )
                )
            }
        }
        return lista
    }

    fun eliminar(idLocal: String) {
        dbHelper.writableDatabase.delete("acciones_pendientes_sync", "idLocal = ?", arrayOf(idLocal))
    }

    fun <T> putCache(key: String, value: T) {
        val db = dbHelper.writableDatabase
        val cv = ContentValues().apply {
            put("cacheKey", key)
            put("jsonValue", gson.toJson(value))
        }
        db.insertWithOnConflict("kv_cache", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun <T> getCache(key: String, typeToken: TypeToken<T>): T? {
        val db = dbHelper.readableDatabase
        val cursor = db.rawQuery("SELECT jsonValue FROM kv_cache WHERE cacheKey = ?", arrayOf(key))
        cursor.use { c ->
            if (c.moveToFirst()) {
                val json = c.getString(0)
                return try {
                    gson.fromJson<T>(json, typeToken.type)
                } catch (_: Exception) {
                    null
                }
            }
        }
        return null
    }
}
