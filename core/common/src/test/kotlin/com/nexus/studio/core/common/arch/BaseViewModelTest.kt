package com.nexus.studio.core.common.arch

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test

private object TestEffect : UiEffect

private class TestViewModel : BaseViewModel<Int, Int>(0) {
    override fun onIntent(intent: Int) {
        setState { it + intent }
    }

    fun launch(succeeds: Boolean) = launchCatching(onError = { setState { -1 } }) {
        if (!succeeds) error("boom")
    }

    fun emit() = emitEffect(TestEffect)
}

@OptIn(ExperimentalCoroutinesApi::class)
class BaseViewModelTest {

    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `intents reduce state`() {
        val viewModel = TestViewModel()
        viewModel.onIntent(5)
        viewModel.onIntent(2)
        assertEquals(7, viewModel.state.value)
    }

    @Test
    fun `launchCatching routes failures to onError`() = runTest(dispatcher) {
        val viewModel = TestViewModel()
        viewModel.launch(succeeds = false)
        advanceUntilIdle()
        assertEquals(-1, viewModel.state.value)
    }

    @Test
    fun `effects are delivered once`() = runTest(dispatcher) {
        val viewModel = TestViewModel()
        viewModel.emit()
        assertSame(TestEffect, viewModel.effects.first())
    }
}
