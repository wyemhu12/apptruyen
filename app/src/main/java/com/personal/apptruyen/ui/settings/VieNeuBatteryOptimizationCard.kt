package com.personal.apptruyen.ui.settings

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryAlert
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import timber.log.Timber

internal fun isIgnoringBatteryOptimizationsSafe(context: Context): Boolean =
    try {
        val powerManager = context.getSystemService(PowerManager::class.java)
        powerManager?.isIgnoringBatteryOptimizations(context.packageName) == true
    } catch (e: Throwable) {
        Timber.w(e, "Battery optimization state query failed")
        false
    }

internal data class AppBatterySettingsTarget(
    val action: String,
    val uriString: String,
)

internal fun buildAppBatterySettingsTarget(packageName: String): AppBatterySettingsTarget =
    AppBatterySettingsTarget(
        action = Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        uriString = "package:$packageName",
    )

internal fun buildAppBatterySettingsIntent(packageName: String): Intent {
    val target = buildAppBatterySettingsTarget(packageName)
    return Intent(target.action).apply {
        data = Uri.parse(target.uriString)
    }
}

internal fun launchAppBatterySettings(context: Context) {
    val intent =
        buildAppBatterySettingsIntent(context.packageName).apply {
            if (context !is Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
    try {
        context.startActivity(intent)
    } catch (e: ActivityNotFoundException) {
        Timber.w(e, "ACTION_APPLICATION_DETAILS_SETTINGS unavailable, opening ACTION_SETTINGS")
        val fallbackIntent =
            Intent(Settings.ACTION_SETTINGS).apply {
                if (context !is Activity) {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
        try {
            context.startActivity(fallbackIntent)
        } catch (fallbackErr: ActivityNotFoundException) {
            Timber.e(fallbackErr, "Unable to open Android settings")
        }
    }
}

@Composable
fun VieNeuBatteryOptimizationCard(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var isUnrestricted by remember(context) {
        mutableStateOf(isIgnoringBatteryOptimizationsSafe(context))
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        isUnrestricted = isIgnoringBatteryOptimizationsSafe(context)
    }

    val containerColor =
        if (isUnrestricted) {
            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
        } else {
            MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.65f)
        }
    val contentColor =
        if (isUnrestricted) {
            MaterialTheme.colorScheme.onSecondaryContainer
        } else {
            MaterialTheme.colorScheme.onTertiaryContainer
        }

    Surface(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
        shape = RoundedCornerShape(12.dp),
        color = containerColor,
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector =
                        if (isUnrestricted) {
                            Icons.Default.BatteryChargingFull
                        } else {
                            Icons.Default.BatteryAlert
                        },
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text =
                        if (isUnrestricted) {
                            "Chạy nền khi tắt màn hình: Đã tối ưu"
                        } else {
                            "Chạy nền khi tắt màn hình: Có thể bị bóp CPU"
                        },
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium,
                    color = contentColor,
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text =
                    if (isUnrestricted) {
                        "App Truyện đã được bỏ giới hạn pin hệ thống. Nếu vẫn nghe giật trên máy Samsung, hãy kiểm tra thêm mục \"Ứng dụng không bao giờ ngủ\"."
                    } else {
                        "Đặt Pin của App Truyện sang \"Không hạn chế\" và thêm vào \"Ứng dụng không bao giờ ngủ\" trên máy Samsung để tránh vỡ tiếng/khựng khi tắt màn hình."
                    },
                style = MaterialTheme.typography.bodySmall,
                color = contentColor.copy(alpha = 0.9f),
            )
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedButton(
                onClick = { launchAppBatterySettings(context) },
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) {
                Text(
                    text = if (isUnrestricted) "Mở cài đặt ứng dụng" else "Mở cài đặt pin",
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}
