package mk.ry.redollars.di

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import mk.ry.redollars.data.db.AppDatabase
import mk.ry.redollars.data.db.MessageDao
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import javax.inject.Qualifier
import javax.inject.Singleton

/** App-lifetime scope for work that must outlive any single ViewModel (WS, DB writes). */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class ApplicationScope

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    // Third-party issuers can rotate. Keep platform trust and OkHttp hostname checks.
    @Provides
    @Singleton
    fun provideOkHttp(): OkHttpClient {
        return OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .pingInterval(0, TimeUnit.SECONDS) // the WS layer sends its own JSON heartbeat
            .build()
    }

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): AppDatabase = AppDatabase.get(context)

    @Provides
    @Singleton
    fun providePreferences(@ApplicationContext context: Context): SharedPreferences {
        return try {
            val masterKeyAlias = MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC)
            val encrypted = EncryptedSharedPreferences.create(
                "redollars_enc",
                masterKeyAlias,
                context,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )

            // v0.3.4 introduced encrypted preferences but did not copy existing
            // auth tokens out of the legacy plain store. Leave the old store untouched
            // if an encrypted write fails.
            val legacy = context.getSharedPreferences("redollars", Context.MODE_PRIVATE)
            val legacyAuthToken = legacy.getString("dollars_auth_token", null)?.takeIf { it.isNotBlank() }
            if (!encrypted.contains("dollars_auth_token") && legacyAuthToken != null) {
                val copied = encrypted.edit().putString("dollars_auth_token", legacyAuthToken).commit()
                if (copied) legacy.edit().remove("dollars_auth_token").apply()
            }
            if (!encrypted.contains("dollars_upload_auth_token")) {
                val uploadToken = legacy.getString("dollars_upload_auth_token", null)?.takeIf { it.isNotBlank() }
                    ?: legacyAuthToken?.takeIf { it.count { ch -> ch == '.' } == 2 }
                uploadToken?.let {
                    val copied = encrypted.edit().putString("dollars_upload_auth_token", it).commit()
                    if (copied) legacy.edit().remove("dollars_upload_auth_token").apply()
                }
            }
            encrypted
        } catch (e: Exception) {
            // Do not fall back to the plaintext "redollars" store. A broken
            // Keystore must not leave dollars_auth_token readable on disk.
            throw IllegalStateException(
                "Encrypted preferences are required; refusing to store the auth token in plaintext",
                e,
            )
        }
    }

    @Provides
    fun provideMessageDao(db: AppDatabase): MessageDao = db.messageDao()

    @Provides
    @Singleton
    @ApplicationScope
    fun provideApplicationScope(): CoroutineScope =
        CoroutineScope(
            SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, throwable ->
                android.util.Log.e("Redollars", "Uncaught in ApplicationScope", throwable)
            },
        )
}
