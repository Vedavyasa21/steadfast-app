package app.steadfast

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent

/** Being a device admin means Android refuses to uninstall Steadfast until admin is switched off. */
class AdminReceiver : DeviceAdminReceiver() {
    override fun onDisableRequested(context: Context, intent: Intent): CharSequence =
        "Steadfast protects you from adult content. It can only be removed from Safe mode."
}
