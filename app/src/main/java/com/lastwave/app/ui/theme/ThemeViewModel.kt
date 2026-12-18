package com.lastwave.app.ui.theme

import androidx.lifecycle.ViewModel
import com.lastwave.app.data.repository.ThemeRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

@HiltViewModel
class ThemeViewModel @Inject constructor(
    themeRepository: ThemeRepository,
) : ViewModel() {

    val uiState = themeRepository.uiState
}
