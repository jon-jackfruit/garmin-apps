package dev.jackfruit.garmintest

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.mtp.MtpConstants
import android.mtp.MtpDevice
import android.mtp.MtpObjectInfo
import android.os.ParcelFileDescriptor
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayInputStream
import java.io.File
import java.time.LocalDate
import kotlin.coroutines.resume

private const val GARMIN_VENDOR_ID = 0x091E
private const val ROOT = -1 // MTP's 0xFFFFFFFF: objects at the top level of a storage
private const val PERMISSION_ACTION = "dev.jackfruit.garmintest.USB_PERMISSION"

/** Talks to the watch over a cable using Android's built-in USB host and MTP classes. */
class GarminUsb(private val context: Context) {
    private val usb = context.getSystemService(Context.USB_SERVICE) as UsbManager

    suspend fun check(log: Log) {
        val host = context.packageManager.hasSystemFeature(PackageManager.FEATURE_USB_HOST)
        log(if (host) "✓ This phone supports USB host (OTG)" else "✗ This phone reports no USB host support")

        val state = ContextCompat.registerReceiver(
            context, null, IntentFilter("android.hardware.usb.action.USB_STATE"), ContextCompat.RECEIVER_EXPORTED,
        )
        val asAccessory = state?.getBooleanExtra("connected", false) == true
        log("Phone is the USB accessory: ${if (asAccessory) "yes" else "no"}")

        val devices = usb.deviceList.values
        log("USB devices the phone can see: ${devices.size}")
        for (d in devices) {
            log("  ${d.manufacturerName ?: "?"} ${d.productName ?: "?"} (%04x:%04x)".format(d.vendorId, d.productId))
            for (i in 0 until d.interfaceCount) d.getInterface(i).let {
                log("    interface $i: class ${it.interfaceClass}/${it.interfaceSubclass}/${it.interfaceProtocol} ${it.name.orEmpty()}")
            }
        }
        if (devices.isEmpty()) {
            log("✗ No USB device found, so no app can reach the watch yet.")
            log("  The phone must be the host. Use a USB-C OTG adapter (USB-C plug to USB-A socket) and put the watch cable's USB-A plug into it.")
            log("  On the watch, set Settings > System > USB Mode to MTP, then reconnect.")
            return
        }
        session(log) { mtp ->
            mtp.deviceInfo?.let { log("✓ MTP open: ${it.manufacturer} ${it.model}, version ${it.version}") }
            val garmin = mtp.garminFolder()
            log("Folders in GARMIN: " + mtp.children(garmin).filter { it.isFolder }.joinToString { it.name })
            val xml = mtp.children(garmin).firstOrNull { it.name.equals("GarminDevice.xml", true) }
            if (xml == null) {
                log("GarminDevice.xml not found, so supported file types are unknown")
            } else {
                val types = acceptedFitTypes(mtp.read(xml).decodeToString())
                log("Watch says it accepts workouts: ${types[5] ?: "not listed"}")
                log("Watch says it accepts schedules: ${types[7] ?: "not listed"}")
            }
            log("✓ USB works. Try sending the week.")
        }
    }

    suspend fun sendWeek(log: Log) = session(log) { mtp ->
        val start = LocalDate.now()
        val files = sampleWeek.map { FitFiles.workoutFile(it, start) } + FitFiles.scheduleFile(sampleWeek, start)
        val folder = mtp.children(mtp.garminFolder()).firstOrNull { it.isFolder && it.name.equals("NewFiles", true) }
            ?: error("No GARMIN/NewFiles folder on the watch")
        val existing = mtp.children(folder)
        for (file in files) {
            // Only ever replaces this app's own files, when the watch has not imported them yet.
            existing.firstOrNull { it.name.equals(file.name, true) }?.let { mtp.device.deleteObject(it.handle) }
            mtp.write(folder, file)
            log("  sent ${file.name} (${file.bytes.size} bytes)")
        }
        val names = mtp.children(folder).map { it.name.lowercase() }
        val missing = files.filter { it.name.lowercase() !in names }
        if (missing.isEmpty()) log("✓ All ${files.size} files are in NewFiles")
        else log("? Not listed after sending: ${missing.joinToString { it.name }}")
        log("Now unplug the watch so it imports them. Then look in Run > Training > Workouts, and in the training calendar.")
    }

    suspend fun fetchRecent(log: Log) = session(log) { mtp ->
        val folder = mtp.children(mtp.garminFolder()).firstOrNull { it.isFolder && it.name.equals("Activity", true) }
            ?: error("No GARMIN/Activity folder on the watch")
        log("Listing activities…")
        val all = mtp.children(folder).filter { it.name.endsWith(".fit", true) }
        log("${all.size} activity files. Reading the latest 5:")
        // Some watches report no dates over MTP. Their file names then give the order.
        all.sortedWith(compareByDescending<Item> { it.modified }.thenByDescending { it.name }).take(5).forEach { item ->
            try {
                val summary = FitFiles.summarise(ByteArrayInputStream(mtp.read(item)))
                if (summary.isEmpty()) log("  ${item.name}: no session in file") else summary.forEach { log("  $it") }
            } catch (e: Exception) {
                log("  ${item.name}: could not read (${e.message})")
            }
        }
        log("✓ Done")
    }

    // --- MTP plumbing ---

    private class Item(val handle: Int, val storage: Int, val name: String, val isFolder: Boolean, val size: Int, val modified: Long)

    private inner class Session(val device: MtpDevice) {
        val deviceInfo get() = device.deviceInfo

        fun garminFolder(): Item {
            val storages = device.storageIds ?: error("The watch did not list its storage. Unlock it and reconnect.")
            for (storage in storages) {
                children(storage, ROOT).firstOrNull { it.isFolder && it.name.equals("GARMIN", true) }?.let { return it }
            }
            error("No GARMIN folder found in ${storages.size} storage area(s)")
        }

        fun children(folder: Item) = children(folder.storage, folder.handle)

        private fun children(storage: Int, parent: Int): List<Item> =
            (device.getObjectHandles(storage, 0, parent) ?: IntArray(0)).toList().mapNotNull { handle ->
                device.getObjectInfo(handle)?.let {
                    Item(handle, storage, it.name.orEmpty(), it.format == MtpConstants.FORMAT_ASSOCIATION, it.compressedSize, it.dateModified)
                }
            }

        fun read(item: Item): ByteArray =
            device.getObject(item.handle, item.size) ?: error("The watch refused to send ${item.name}")

        fun write(folder: Item, file: FitFile) {
            val info = MtpObjectInfo.Builder()
                .setStorageId(folder.storage)
                .setParent(folder.handle)
                .setFormat(MtpConstants.FORMAT_UNDEFINED)
                .setCompressedSize(file.bytes.size.toLong())
                .setName(file.name)
                .build()
            val created = device.sendObjectInfo(info) ?: error("The watch refused ${file.name}")
            val temp = File(context.cacheDir, file.name).apply { writeBytes(file.bytes) }
            try {
                ParcelFileDescriptor.open(temp, ParcelFileDescriptor.MODE_READ_ONLY).use {
                    check(device.sendObject(created.objectHandle, file.bytes.size.toLong(), it)) { "Sending ${file.name} failed part-way" }
                }
            } finally {
                temp.delete()
            }
        }
    }

    private suspend fun session(log: Log, block: suspend (Session) -> Unit) {
        val device = usb.deviceList.values.firstOrNull { it.vendorId == GARMIN_VENDOR_ID }
            ?: error("No Garmin device on USB. Run 'Check connection' for details.")
        if (!usb.hasPermission(device) && !askPermission(device)) error("USB permission was not granted")
        val mtp = withContext(Dispatchers.IO) { open(device) }
        try {
            // Log lines go back to the UI thread; the USB work stays on IO.
            withContext(Dispatchers.IO) { block(Session(mtp)) }
        } finally {
            mtp.close()
        }
    }

    private fun open(device: UsbDevice): MtpDevice {
        repeat(2) { attempt ->
            val connection = usb.openDevice(device) ?: error("Android could not open the USB device")
            // Second try: take the interface from whatever else holds it, usually Android's own file browser.
            if (attempt == 1) for (i in 0 until device.interfaceCount) connection.claimInterface(device.getInterface(i), true)
            val mtp = MtpDevice(device)
            if (mtp.open(connection)) return mtp
            connection.close()
            Thread.sleep(500)
        }
        error("The watch is on USB but would not open an MTP session. Set USB Mode to MTP on the watch, close any file manager, then reconnect.")
    }

    private suspend fun askPermission(device: UsbDevice): Boolean = withTimeoutOrNull(60_000) {
        suspendCancellableCoroutine { cont ->
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(c: Context, intent: Intent) {
                    context.unregisterReceiver(this)
                    if (cont.isActive) cont.resume(usb.hasPermission(device))
                }
            }
            ContextCompat.registerReceiver(context, receiver, IntentFilter(PERMISSION_ACTION), ContextCompat.RECEIVER_NOT_EXPORTED)
            cont.invokeOnCancellation { runCatching { context.unregisterReceiver(receiver) } }
            val intent = Intent(PERMISSION_ACTION).setPackage(context.packageName)
            usb.requestPermission(device, PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_IMMUTABLE))
        }
    } ?: false
}
