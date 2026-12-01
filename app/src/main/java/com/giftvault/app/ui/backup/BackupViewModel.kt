package com.giftvault.app.ui.backup

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.giftvault.app.core.backup.BackupManager
import com.giftvault.app.core.backup.RestoreManager
import com.giftvault.app.core.security.ShamirSecretSharing
import com.giftvault.app.core.security.SteganographyManager
import java.io.File
import java.io.FileOutputStream
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class BackupUiState(
    val isExporting: Boolean = false,
    val isImporting: Boolean = false,
    val message: String? = null,
    val error: String? = null
)

@HiltViewModel
class BackupViewModel @Inject constructor(
    private val backupManager: BackupManager,
    private val restoreManager: RestoreManager,
    private val steganographyManager: SteganographyManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(BackupUiState())
    val uiState: StateFlow<BackupUiState> = _uiState.asStateFlow()

    fun performExport(password: String, uri: Uri) {
        if (password.isBlank()) {
            _uiState.update { it.copy(error = "Password cannot be empty") }
            return
        }
        _uiState.update { it.copy(isExporting = true, error = null, message = null) }
        viewModelScope.launch {
            val result = backupManager.exportBackup(password, uri)
            _uiState.update { state ->
                state.copy(
                    isExporting = false,
                    message = if (result.isSuccess) "Backup successfully exported" else null,
                    error = result.exceptionOrNull()?.message
                )
            }
        }
    }

    fun performImport(password: String, uri: Uri) {
        if (password.isBlank()) {
            _uiState.update { it.copy(error = "Password cannot be empty") }
            return
        }
        _uiState.update { it.copy(isImporting = true, error = null, message = null) }
        viewModelScope.launch {
            val result = restoreManager.importBackup(password, uri)
            _uiState.update { state ->
                state.copy(
                    isImporting = false,
                    message = if (result.isSuccess) "Successfully restored ${result.getOrNull()} cards" else null,
                    error = result.exceptionOrNull()?.message
                )
            }
        }
    }

    fun performStegoExport(password: String, customCarrierUri: Uri? = null) {
        if (password.isBlank()) {
            _uiState.update { it.copy(error = "Password cannot be empty") }
            return
        }
        _uiState.update { it.copy(isExporting = true, error = null, message = null) }
        viewModelScope.launch {
            try {
                val backupBytes = backupManager.createBackupDataJsonBytes()
                val fullPayload = steganographyManager.encryptPayload(backupBytes, password)
                val carrier = if (customCarrierUri != null) {
                    steganographyManager.loadCarrierBitmapFromUri(customCarrierUri, fullPayload.size)
                } else {
                    steganographyManager.createScenicCarrierBitmap()
                }
                val stegoBitmap = steganographyManager.embedPayloadIntoBitmap(carrier, fullPayload)
                if (carrier !== stegoBitmap) carrier.recycle()
                val uri = steganographyManager.saveStegoImageToGallery(stegoBitmap)
                stegoBitmap.recycle()
                _uiState.update {
                    it.copy(
                        isExporting = false,
                        message = if (uri != null) "Steganographic vault hidden in Photo Gallery (Pictures/GiftVault)!" else "Failed to save steganographic photo"
                    )
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(isExporting = false, error = e.message) }
            }
        }
    }

    fun performShamirExport(backupDestinationUri: Uri, context: Context) {
        _uiState.update { it.copy(isExporting = true, error = null, message = null) }
        viewModelScope.launch {
            try {
                val masterKey = ShamirSecretSharing.generateMasterKey32()
                val exportRes = backupManager.exportBackupWithMasterKey(masterKey, backupDestinationUri)
                if (exportRes.isFailure) {
                    throw exportRes.exceptionOrNull() ?: IllegalStateException("Failed to write Shamir backup file")
                }

                // If raw compressed wallet fits under 900 bytes, also bundle directly inside shards as bonus compact resilience
                val rawEnc = backupManager.createEncryptedBackupBytesWithMasterKey(masterKey)
                val embedded = if (rawEnc.size <= 900) rawEnc else null
                val shards = ShamirSecretSharing.splitSecret(masterKey, threshold = 3, totalShards = 5, embeddedPayload = embedded)
                val sheetBmp = ShamirSecretSharing.renderPrintableShardSheet(shards)

                val sharesDir = File(context.cacheDir, "shares").apply { if (!exists()) mkdirs() }
                val sheetFile = File(sharesDir, "GiftVault_Shamir_3of5_Shards.png")
                FileOutputStream(sheetFile).use { out ->
                    sheetBmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
                }
                sheetBmp.recycle()

                val sheetUri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", sheetFile)
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "image/png"
                    putExtra(Intent.EXTRA_STREAM, sheetUri)
                    putExtra(Intent.EXTRA_SUBJECT, "GiftVault 3-of-5 Recovery Shards Sheet")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(Intent.createChooser(shareIntent, "Save or Print 3-of-5 Paper Shards").apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                })

                _uiState.update {
                    it.copy(
                        isExporting = false,
                        message = "Shamir .giftvault saved & 3-of-5 QR Shards sheet generated!"
                    )
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(isExporting = false, error = e.message) }
            }
        }
    }

    fun performStegoImport(password: String, uri: Uri, context: Context) {
        if (password.isBlank()) {
            _uiState.update { it.copy(error = "Password cannot be empty") }
            return
        }
        _uiState.update { it.copy(isImporting = true, error = null, message = null) }
        viewModelScope.launch {
            try {
                val ins = context.contentResolver.openInputStream(uri)
                    ?: throw IllegalArgumentException("Cannot open image")
                val options = BitmapFactory.Options().apply {
                    inPremultiplied = false
                    inScaled = false
                    inPreferredConfig = android.graphics.Bitmap.Config.ARGB_8888
                }
                val bitmap = BitmapFactory.decodeStream(ins, null, options)
                    ?: throw IllegalArgumentException("Not a valid image bitmap")
                val decrypted = steganographyManager.extractAndDecryptPayload(bitmap, password)
                val count = restoreManager.restoreFromJsonBytes(decrypted)
                _uiState.update {
                    it.copy(
                        isImporting = false,
                        message = "Successfully extracted and restored $count items from Steganographic image!"
                    )
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(isImporting = false, error = e.message) }
            }
        }
    }

    fun clearMessages() {
        _uiState.update { it.copy(message = null, error = null) }
    }
}
