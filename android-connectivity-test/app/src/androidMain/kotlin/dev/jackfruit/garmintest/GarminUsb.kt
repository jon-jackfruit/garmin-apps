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
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.coroutines.resume

private const val GARMIN_VENDOR_ID = 0x091E
private const val GARMIN_MODE_PRODUCT_ID = 0x0003 // what the watch reports when it is not in MTP mode
private const val ROOT = -1 // MTP's 0xFFFFFFFF: objects at the top level of a storage
private const val PERMISSION_ACTION = "dev.jackfruit.garmintest.USB_PERMISSION"

/** Talks to the watch over a cable using Android's built-in USB host and MTP classes. */
class GarminUsb(private val context: Context, private val inFront: () -> Boolean) {
    private val usb = context.getSystemService(Context.USB_SERVICE) as UsbManager

    private var busy = false

    private fun watch(): UsbDevice? = usb.deviceList.values.firstOrNull { it.vendorId == GARMIN_VENDOR_ID }

    /** Live connection state for the screen. Also asks for USB access as soon as the watch is ready. */
    fun status(): Flow<String> = flow {
        var asked: String? = null
        while (true) {
            val device = watch()
            emit(
                when {
                    device == null -> "○ Watch not connected"
                    device.productId == GARMIN_MODE_PRODUCT_ID -> "◐ Watch found, not ready. If it asks to use MTP, say yes."
                    !usb.hasPermission(device) -> "◐ Watch found. Allow access when Android asks."
                    else -> "● Watch ready"
                },
            )
            if (!busy && device != null && device.productId != GARMIN_MODE_PRODUCT_ID &&
                asked != device.deviceName && !usb.hasPermission(device)
            ) {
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
            log("  The phone must be in charge of the connection. Plug a USB hub into the phone, and the watch cable into the hub.")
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

    suspend fun sendWeek(log: Log) {
        val start = LocalDate.now()
        send(sampleWeek.map { FitFiles.workoutFile(it, start) } + FitFiles.scheduleFile(sampleWeek, start), log)
    }

    suspend fun sendFormatTests(log: Log) {
        Format.entries.forEachIndexed { i, f -> log("  FORMAT ${'A' + i}: ${f.about}") }
        send(FitFiles.formatTests(LocalDateTime.now()), log)
    }

    private suspend fun send(files: List<FitFile>, log: Log) = session(log) { mtp ->
        val folder = mtp.children(mtp.garminFolder()).firstOrNull { it.isFolder && it.name.equals("NewFiles", true) }
            ?: error("No GARMIN/NewFiles folder on the watch")
        mtp.learnPacketStyle()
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
        log("NEXT: unplug the watch and wait a minute. It only imports files after it is unplugged.")
        log("Then plug it back in and tap Check import.")
    }

    /** After the watch has been unplugged and reconnected: did it take the files in, or reject them? */
    suspend fun checkImport(log: Log) = session(log) { mtp ->
        log("Searching every folder on the watch…")
        val all = mtp.walk(mtp.garminFolder(), "", skip = setOf("Audio", "Activity"))
        val waiting = all.filter { it.path.startsWith("NewFiles/", true) && it.item.name.startsWith("GT", true) }
        if (waiting.isNotEmpty()) {
            log("✗ ${waiting.size} sent file(s) are still waiting in NewFiles: ${waiting.joinToString { it.item.name }}")
            log("Unplug the watch, wait a minute, plug it back in, then tap Check import again.")
            return@session
        }
        val subfolders = all.filter { it.item.isFolder && "/" in it.path }.map { it.path }
        log("Subfolders: ${subfolders.joinToString().ifEmpty { "none" }}")
        val planning = all.filter { !it.item.isFolder && it.path.substringBefore('/').lowercase() in setOf("workouts", "schedule", "calendar", "coach") }
        log("Files in Workouts, Schedule, Calendar and Coach:")
        planning.take(60).forEach { log("  ${it.path} (${it.item.size} bytes)") }

        // Workouts can be anywhere, so read every small FIT file. The likely folders go first in case there are many.
        val candidates = all.filter { !it.item.isFolder && it.item.name.endsWith(".fit", true) && it.item.size in 50..20_000 }
            .sortedBy { it !in planning }.take(200)
        val workouts = candidates.mapNotNull { file ->
            runCatching { FitFiles.readWorkout(mtp.read(file.item)) }.getOrNull()?.let { file.path to it }
        }
        log("Workouts found (${candidates.size} files read):")
        workouts.forEach { (path, w) -> log("  \"${w.name}\" in $path") }

        val schedule = all.firstOrNull { it.path.equals("Schedule/Schedule.fit", true) }
        if (schedule == null) {
            log("✗ No Schedule/Schedule.fit on the watch")
            return@session
        }
        log("Calendar entries:")
        val entries = FitFiles.readSchedule(mtp.read(schedule.item))
        var linked = 0
        for (entry in entries) {
            val match = workouts.firstOrNull { it.second.id == entry.workout }
            if (match != null) linked++
            log("  ${entry.date}: " + (match?.let { "✓ \"${it.second.name}\" (${it.first})" } ?: "✗ its workout is not on the watch"))
        }
        log("${if (linked == entries.size) "✓" else "✗"} $linked of ${entries.size} calendar entries have their workout")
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

    private class Found(val path: String, val item: Item)

    private inner class Session(val device: MtpDevice) {
        val deviceInfo get() = device.deviceInfo

        fun garminFolder(): Item {
            val storages = device.storageIds ?: error("The watch did not list its storage. Unlock it and reconnect.")
            for (storage in storages) {
                children(storage, ROOT).firstOrNull { it.isFolder && it.name.equals("GARMIN", true) }?.let { return it }
            }
            error("No GARMIN folder found in ${storages.size} storage area(s)")
        }

        /** Everything under [folder], with paths. Folders in [skip] are left out, as they can be very large. */
        fun walk(folder: Item, path: String, skip: Set<String>, depth: Int = 4): List<Found> =
            children(folder).filter { it.name !in skip }.flatMap { child ->
                val here = Found(path + child.name, child)
                if (child.isFolder && depth > 1) listOf(here) + walk(child, "$path${child.name}/", skip, depth - 1) else listOf(here)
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

    private suspend fun session(log: Log, block: suspend (Session) -> Unit) {
        busy = true
        try {
            val mtp = connect(log)
            try {
                withContext(Dispatchers.IO) { block(Session(mtp)) }
            } finally {
                mtp.close()
            }
        } finally {
            busy = false
        }
    }

    /** Waits for the watch to finish connecting. It appears first in Garmin mode, then again as an MTP device. */
    private suspend fun connect(log: Log): MtpDevice {
        var last = ""
        suspend fun say(line: String) { if (line != last) { last = line; log(line) } }
        val deadline = SystemClock.elapsedRealtime() + 45_000
        while (SystemClock.elapsedRealtime() < deadline) {
            val device = watch()
            when {
                device == null -> say("Waiting for the watch. Plug it in through the hub.")
                device.productId == GARMIN_MODE_PRODUCT_ID -> say("Waiting for MTP mode. If the watch asks to use MTP, say yes.")
                !usb.hasPermission(device) -> {
                    say("Waiting for USB access. Tap OK when Android asks.")
                    delay(1000) // lets Android's own prompt appear first, which takes the focus from this app
                    if (inFront() && !usb.hasPermission(device)) askPermission(device)
                }
                else -> {
                    val mtp = withContext(Dispatchers.IO) { open(device) }
                    if (mtp != null) return mtp
                    say("Watch found but busy, retrying…")
                }
            }
            delay(1000)
        }
        error("Gave up after 45 seconds. Last step: $last")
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
