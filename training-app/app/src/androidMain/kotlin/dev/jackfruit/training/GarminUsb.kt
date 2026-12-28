package dev.jackfruit.training

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.mtp.MtpConstants
import android.mtp.MtpDevice
import android.mtp.MtpObjectInfo
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayInputStream
import java.io.File
import kotlin.coroutines.resume

private const val GARMIN_VENDOR_ID = 0x091E
private const val GARMIN_MODE_PRODUCT_ID = 0x0003 // what the watch reports when it is not in MTP mode
private const val ROOT = -1 // MTP's 0xFFFFFFFF: objects at the top level of a storage
private const val PERMISSION_ACTION = "dev.jackfruit.training.USB_PERMISSION"

/** Talks to the watch over a cable using Android's built-in USB host and MTP classes. */
class GarminUsb(private val context: Context, private val inFront: () -> Boolean) : Watch {
    private val usb = context.getSystemService(Context.USB_SERVICE) as UsbManager

    private var busy = false

    private fun watch(): UsbDevice? = usb.deviceList.values.firstOrNull { it.vendorId == GARMIN_VENDOR_ID }

    /** Live connection state. Also asks for USB access as soon as the watch is ready. */
    override val status: Flow<WatchStatus> = flow {
        var asked: String? = null
        while (true) {
            val device = watch()
            val state = when {
                device == null -> WatchStatus.NotConnected
                device.productId == GARMIN_MODE_PRODUCT_ID -> WatchStatus.WrongMode
                !usb.hasPermission(device) -> WatchStatus.NeedsAccess
                else -> WatchStatus.Ready
            }
            emit(state)
            if (!busy && state == WatchStatus.NeedsAccess && device != null && asked != device.deviceName) {
                // Android may show its own prompt on plugging in. Only ask if it has not.
                delay(3000)
                if (!busy && inFront() && watch()?.deviceName == device.deviceName && !usb.hasPermission(device)) {
                    asked = device.deviceName
                    askPermission(device)
                }
            }
            delay(1000)
        }
    }.distinctUntilChanged()

    override suspend fun send(workouts: List<Scheduled>, progress: (String) -> Unit) = session(progress) { mtp, say ->
        val files = FitFiles.files(workouts)
        val folder = mtp.children(mtp.garminFolder()).firstOrNull { it.isFolder && it.name.equals("NewFiles", true) }
            ?: error("The watch has no NewFiles folder.")
        mtp.learnPacketStyle()
        // Clears anything this app sent earlier that the watch has not imported yet. Nothing else is touched.
        mtp.children(folder).filter { it.name.startsWith(FitFiles.PREFIX, true) }.forEach { mtp.device.deleteObject(it.handle) }
        files.forEachIndexed { i, file ->
            say("Sending ${i + 1} of ${files.size}…")
            mtp.write(folder, file)
        }
        val arrived = mtp.children(folder).map { it.name.lowercase() }.toSet()
        val missing = files.count { it.name.lowercase() !in arrived }
        check(missing == 0) { "$missing of ${files.size} files did not arrive. Reconnect the watch and try again." }
    }

    override suspend fun fetch(known: Set<String>, progress: (String) -> Unit): List<Activity> = session(progress) { mtp, say ->
        val folder = mtp.children(mtp.garminFolder()).firstOrNull { it.isFolder && it.name.equals("Activity", true) }
            ?: error("The watch has no Activity folder.")
        val new = mtp.children(folder).filter { it.name.endsWith(".fit", true) && it.name !in known }
        val unreadable = mutableListOf<String>()
        val found = new.flatMapIndexed { i, item ->
            say("Reading activity ${i + 1} of ${new.size}…")
            try {
                FitFiles.activities(item.name, ByteArrayInputStream(mtp.read(item)))
            } catch (e: Exception) {
                unreadable += "${item.name} (${e.message})"
                emptyList()
            }
        }
        if (unreadable.isNotEmpty()) say("Skipped unreadable files: ${unreadable.joinToString()}")
        found
    }

    // --- MTP plumbing ---

    private class Item(val handle: Int, val storage: Int, val name: String, val isFolder: Boolean, val size: Int, val modified: Long)

    private inner class Session(val device: MtpDevice) {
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

        /**
         * Must run before the first write. Android's MTP code can send a header and its data together or
         * separately, and only finds out which the device wants by reading a file from it. The watch wants them
         * separate, which is not Android's default, so writing first gets refused.
         */
        fun learnPacketStyle() {
            val small = children(garminFolder()).filter { !it.isFolder && it.size > 0 }.minByOrNull { it.size }
                ?: error("Found no file to read before writing")
            read(small)
        }

        fun write(folder: Item, file: FitFile) {
            val info = MtpObjectInfo.Builder()
                .setStorageId(folder.storage)
                .setParent(folder.handle)
                .setFormat(MtpConstants.FORMAT_UNDEFINED)
                .setCompressedSize(file.bytes.size.toLong())
                .setName(file.name)
                .build()
            val created = device.sendObjectInfo(info) ?: error("The watch refused ${file.name}. Unplug it and reconnect before trying again.")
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

    /** Runs [block] off the main thread. Its messages come back on the main thread, in order. */
    private suspend fun <T> session(progress: (String) -> Unit, block: suspend (Session, suspend (String) -> Unit) -> T): T {
        busy = true
        try {
            val mtp = connect(progress)
            try {
                return withContext(Dispatchers.IO) { block(Session(mtp)) { withContext(Dispatchers.Main) { progress(it) } } }
            } finally {
                mtp.close()
            }
        } finally {
            busy = false
        }
    }

    /** Waits for the watch to finish connecting. It appears first in Garmin mode, then again as an MTP device. */
    private suspend fun connect(log: (String) -> Unit): MtpDevice {
        var last = ""
        suspend fun say(line: String) { if (line != last) { last = line; log(line) } }
        val deadline = SystemClock.elapsedRealtime() + 45_000
        while (SystemClock.elapsedRealtime() < deadline) {
            val device = watch()
            when {
                device == null -> say("Plug in your watch through the USB hub.")
                device.productId == GARMIN_MODE_PRODUCT_ID -> say("If the watch asks to use MTP, say yes.")
                !usb.hasPermission(device) -> {
                    say("Tap OK when Android asks for access.")
                    delay(1000) // lets Android's own prompt appear first, which takes the focus from this app
                    if (inFront() && !usb.hasPermission(device)) askPermission(device)
                }
                else -> {
                    val mtp = withContext(Dispatchers.IO) { open(device) }
                    if (mtp != null) return mtp
                    say("The watch is busy. Trying again…")
                }
            }
            delay(1000)
        }
        error("Could not connect to your watch. Check the cable, then try again. ($last)")
    }

    private fun open(device: UsbDevice): MtpDevice? {
        val connection = usb.openDevice(device) ?: return null
        // Takes the interface from whatever else holds it, usually Android's own file browser.
        for (i in 0 until device.interfaceCount) connection.claimInterface(device.getInterface(i), true)
        val mtp = MtpDevice(device)
        if (mtp.open(connection)) return mtp
        connection.close()
        return null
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
