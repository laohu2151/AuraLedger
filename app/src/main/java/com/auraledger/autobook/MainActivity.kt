package com.auraledger.autobook

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.compose.viewModel
import com.auraledger.autobook.ui.MainViewModel
import com.auraledger.autobook.ui.screens.MainScreen
import com.auraledger.autobook.ui.theme.AuraLedgerTheme

class MainActivity : ComponentActivity() {

    private var viewModelRef: MainViewModel? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AuraLedgerTheme {
                val vm: MainViewModel = viewModel()
                viewModelRef = vm
                MainScreen(viewModel = vm)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // 从系统设置页开启无障碍/通知栏返回后自动刷新引擎状态灯
        viewModelRef?.refreshPermissions()
    }
}
