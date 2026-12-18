package com.example.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.AppContainer
import com.example.DocuPixApp

@Composable
fun rememberAppContainer(): AppContainer {
    val app = LocalContext.current.applicationContext as DocuPixApp
    return app.container
}

@Composable
inline fun <reified VM : ViewModel> appViewModel(
    crossinline creator: (AppContainer) -> VM
): VM {
    val container = rememberAppContainer()
    return viewModel(
        factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return creator(container) as T
            }
        }
    )
}
