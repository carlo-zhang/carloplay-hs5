package com.shilapi.xcertplay.media

/** One music renderer, one consumer thread. Only a sequence gap delays delivery. */
internal class MusicPacketOrder(private val emit: (ByteArray, Int) -> Unit) {
    private class Packet(val seq: Int, val data: ByteArray, val sample: Int, val arrivalNs: Long)
    private val waiting = ArrayList<Packet>(MAX_PENDING)
    private val delivered = LongArray(32) { -1L }
    private var source = 0
    private var expected = -1
    private var lastSample = 0
    private var lastArrivalNs = 0L

    val pending: Int get() = waiting.size
    var reordered = 0L
        private set
    var duplicates = 0L
        private set
    var late = 0L
        private set
    var missing = 0L
        private set
    var resets = 0L
        private set

    fun offer(rtp: ByteArray, sample: Int, arrivalNs: Long) {
        // Preserve the existing path for senders without a fixed RTP v2 header.
        if (rtp.size < 12 || rtp[0] != 0x80.toByte()) {
            drain(arrivalNs, force = true)
            expected = -1
            emit(rtp, sample)
            return
        }
        val seq = u16(rtp, 2)
        val ssrc = (u16(rtp, 8) shl 16) or u16(rtp, 10)
        val gap = distance(seq)
        val idle = arrivalNs - lastArrivalNs >= RESET_IDLE_NS
        lastArrivalNs = arrivalNs
        // A very late packet should not reset a healthy stream or discard pending music.
        if (expected >= 0 && source == ssrc && !idle && gap < -128 && sample - lastSample <= 0) {
            late++
            return
        }
        if (expected < 0 || ssrc != source || (idle && gap != 0) || gap !in -128..128) {
            if (expected >= 0) resets++
            source = ssrc
            waiting.clear()
            delivered.fill(-1L)
            deliver(seq, rtp, sample)
            return
        }

        tick(arrivalNs)
        val delta = distance(seq)
        if (delta < 0) {
            when {
                delivered[seq % delivered.size] == identity(seq, sample) -> duplicates++
                // Some senders reuse a sequence number as the sample clock advances.
                sample - lastSample > 0 -> {
                    waiting.clear()
                    resets++
                    deliver(seq, rtp, sample)
                }
                else -> late++
            }
            return
        }
        if (delta == 0) {
            if (waiting.isNotEmpty()) reordered++
            deliver(seq, rtp, sample)
        } else {
            var index = 0
            while (index < waiting.size && distance(waiting[index].seq) < delta) index++
            if (index < waiting.size) {
                if (waiting[index].seq == seq) {
                    duplicates++
                    return
                }
                reordered++
            }
            waiting.add(index, Packet(seq, rtp, sample, arrivalNs))
        }
        tick(arrivalNs)
    }

    fun tick(nowNs: Long) = drain(nowNs, force = false)

    private fun drain(nowNs: Long, force: Boolean) {
        while (waiting.isNotEmpty()) {
            val gap = distance(waiting[0].seq)
            // Later arrivals may sort ahead of the oldest. Never extend its deadline.
            if (gap > 0 && !force && waiting.size < MAX_PENDING &&
                waiting.none { nowNs - it.arrivalNs >= WAIT_NS }) return
            missing += gap
            val packet = waiting.removeAt(0)
            deliver(packet.seq, packet.data, packet.sample)
        }
    }

    private fun deliver(seq: Int, data: ByteArray, sample: Int) {
        expected = (seq + 1) and 0xffff
        lastSample = sample
        delivered[seq % delivered.size] = identity(seq, sample)
        emit(data, sample)
    }

    private fun distance(seq: Int) = (seq - expected).toShort().toInt()
    private fun identity(seq: Int, sample: Int) = (seq.toLong() shl 32) or (sample.toLong() and 0xffff_ffffL)
    private fun u16(data: ByteArray, i: Int) =
        ((data[i].toInt() and 255) shl 8) or (data[i + 1].toInt() and 255)

    private companion object {
        const val WAIT_NS = 30_000_000L
        const val RESET_IDLE_NS = 1_000_000_000L
        const val MAX_PENDING = 8
    }
}
