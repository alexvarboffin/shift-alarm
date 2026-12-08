package com.walhalla.shiftalarm

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DateTicksTest {
    @Test
    fun registersExactlyTheThreeDateActions() = runBlocking {
        val source = FakeRegistrar()
        val job = launch(Dispatchers.Unconfined) { dateTicks(source, dateReceiverFlags(33)).collect {} }
        assertEquals(SystemDateActions.ALLOWED, source.actions)
        assertEquals(3, source.actions!!.size)
        job.cancel()
        job.join()
    }

    @Test
    fun eachAllowedActionEmitsOneTick() = runBlocking {
        val source = FakeRegistrar()
        val emissions = mutableListOf<Unit>()
        val job = launch(Dispatchers.Unconfined) {
            dateTicks(source, dateReceiverFlags(33)).collect { emissions += it }
        }
        assertRegisteredForDateActions(source)
        source.emit(SystemDateActions.TIMEZONE_CHANGED)
        source.emit(SystemDateActions.DATE_CHANGED)
        source.emit(SystemDateActions.TIME_SET)
        assertEquals(3, emissions.size)
        job.cancel()
        job.join()
    }

    @Test
    fun bootCompletedDoesNotEmit() = runBlocking {
        val source = FakeRegistrar()
        val emissions = mutableListOf<Unit>()
        val job = launch(Dispatchers.Unconfined) {
            dateTicks(source, dateReceiverFlags(33)).collect { emissions += it }
        }
        assertRegisteredForDateActions(source)
        source.emit("android.intent.action.BOOT_COMPLETED")
        assertEquals(0, emissions.size)
        job.cancel()
        job.join()
    }

    @Test
    fun cancellingCollectorUnregisters() = runBlocking {
        val source = FakeRegistrar()
        val job = launch(Dispatchers.Unconfined) { dateTicks(source, dateReceiverFlags(33)).collect {} }
        assertFalse(source.unregistered)
        job.cancel()
        job.join()
        assertTrue(source.unregistered)
    }

    @Test
    fun flagPassedToRegistrarIsNotExportedOnSdk32_33_34() = runBlocking {
        for (sdk in listOf(32, 33, 34)) {
            val source = FakeRegistrar()
            val flags = dateReceiverFlags(sdk)
            val job = launch(Dispatchers.Unconfined) { dateTicks(source, flags).collect {} }
            assertEquals(RECEIVER_NOT_EXPORTED_FLAG, flags)
            assertEquals(0x4, source.flags)
            job.cancel()
            job.join()
        }
    }
}

private fun assertRegisteredForDateActions(source: FakeRegistrar) {
    assertEquals(SystemDateActions.ALLOWED, source.actions)
    assertEquals(3, source.actions!!.size)
}

private class FakeRegistrar : ReceiverRegistrar {
    var actions: Set<String>? = null
    var flags: Int? = null
    var listener: ((String) -> Unit)? = null
    var unregistered: Boolean = false

    override fun register(
        actions: Set<String>,
        flags: Int,
        onAction: (String) -> Unit,
    ): () -> Unit {
        this.actions = actions
        this.flags = flags
        this.listener = onAction
        return { unregistered = true }
    }

    fun emit(action: String) {
        listener?.invoke(action)
    }
}
