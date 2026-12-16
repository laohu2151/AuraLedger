package com.auraledger.autobook.overlay

import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.auraledger.autobook.AuraLedgerApp
import com.auraledger.autobook.engine.IslandPopupEvent
import com.auraledger.autobook.ui.components.DynamicIslandPopup

/**
 * 为 WindowManager 独立悬浮 ComposeView 提供完整的 Lifecycle + SavedState + ViewModel 宿主
 */
private class OverlayLifecycleOwner :
    LifecycleOwner,
    ViewModelStoreOwner,
    SavedStateRegistryOwner {

    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateController = SavedStateRegistryController.create(this)
    override val viewModelStore = ViewModelStore()

    override val lifecycle: Lifecycle
        get() = lifecycleRegistry

    override val savedStateRegistry: SavedStateRegistry
        get() = savedStateController.savedStateRegistry

    fun onCreate() {
        savedStateController.performRestore(null)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
    }

    fun onDestroy() {
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        viewModelStore.clear()
    }
}

/**
 * 系统全局灵动岛悬浮窗服务：
 * 在支付宝 / 微信支付 / 云闪付付款完成的瞬间，直接在屏幕顶部弹出流体毛玻璃灵动岛卡片
 */
class DynamicIslandOverlayService : Service() {

    private var windowManager: WindowManager? = null
    private var composeView: ComposeView? = null
    private var overlayOwner: OverlayLifecycleOwner? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (composeView == null) {
            attachOverlayWindow()
        }
        return START_NOT_STICKY
    }

    private fun attachOverlayWindow() {
        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        windowManager = wm

        val owner = OverlayLifecycleOwner().also { it.onCreate() }
        overlayOwner = owner

        val coordinator = AuraLedgerApp.instance.coordinator
        val view = ComposeView(this).apply {
            setViewTreeLifecycleOwner(owner)
            setViewTreeViewModelStoreOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            setContent {
                val activeEvent by coordinator.activeIslandEvent.collectAsState()
                val event = activeEvent
                if (event != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        DynamicIslandPopup(
                            event = event,
                            onUpdateBill = { cat, sceneIdx ->
                                coordinator.updateActiveIslandBill(
                                    billId = event.billId,
                                    category = cat,
                                    sceneArtIndex = sceneIdx
                                )
                            },
                            onRequestPickPhoto = null,
                            onDismiss = {
                                coordinator.dismissActiveIsland()
                                removeOverlayAndStop()
                            }
                        )
                    }
                } else {
                    removeOverlayAndStop()
                }
            }
        }

        val layoutType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            layoutType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = 28
        }

        composeView = view
        wm.addView(view, params)
    }

    private fun removeOverlayAndStop() {
        composeView?.let { view ->
            runCatching { windowManager?.removeView(view) }
        }
        composeView = null
        overlayOwner?.onDestroy()
        overlayOwner = null
        stopSelf()
    }

    override fun onDestroy() {
        removeOverlayAndStop()
        super.onDestroy()
    }

    companion object {
        fun showPopup(context: Context, @Suppress("UNUSED_PARAMETER") event: IslandPopupEvent) {
            val intent = Intent(context, DynamicIslandOverlayService::class.java)
            context.startService(intent)
        }
    }
}
