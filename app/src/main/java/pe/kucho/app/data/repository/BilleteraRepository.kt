package pe.kucho.app.data.repository

import com.google.gson.reflect.TypeToken
import java.io.IOException
import pe.kucho.app.KuchoApplication
import pe.kucho.app.data.local.db.AccionPendienteDao
import pe.kucho.app.data.local.db.KuchoDbHelper
import pe.kucho.app.data.model.BilleteraResponse
import pe.kucho.app.data.model.RecargarBilleteraRequest
import pe.kucho.app.data.network.NetworkChecker
import pe.kucho.app.data.network.RetrofitClient

class BilleteraRepository {
    private val api = RetrofitClient.apiService
    private val cacheDao by lazy {
        try {
            AccionPendienteDao(KuchoDbHelper.getInstance(KuchoApplication.instance))
        } catch (_: Exception) { null }
    }

    suspend fun obtenerMiBilletera(): Result<BilleteraResponse> {
        val type = object : TypeToken<BilleteraResponse>() {}
        val hayRed = try { NetworkChecker.isConnected(KuchoApplication.instance) } catch (_: Throwable) { true }
        if (hayRed) {
            try {
                val res = api.obtenerMiBilletera()
                if (res.isSuccessful && res.body() != null) {
                    cacheDao?.putCache("mi_billetera", res.body()!!)
                    return Result.success(res.body()!!)
                }
            } catch (_: IOException) {
            } catch (e: Exception) {
                cacheDao?.getCache("mi_billetera", type)?.let { return Result.success(it) }
                return Result.failure(e)
            }
        }
        return cacheDao?.getCache("mi_billetera", type)?.let { Result.success(it) }
            ?: Result.failure(Exception("Sin conexión a internet. Verifica tu red."))
    }

    suspend fun recargarSaldo(monto: Double): Result<BilleteraResponse> {
        return try {
            val res = api.recargarBilletera(RecargarBilleteraRequest(monto))
            if (res.isSuccessful && res.body() != null) Result.success(res.body()!!)
            else Result.failure(Exception("Error al recargar billetera (${res.code()})"))
        } catch (e: IOException) {
            Result.failure(Exception("Recargar saldo requiere conexión a internet."))
        } catch (e: Exception) { Result.failure(e) }
    }
}
