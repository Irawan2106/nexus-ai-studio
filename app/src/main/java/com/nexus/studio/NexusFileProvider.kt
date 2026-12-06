package com.nexus.studio

import androidx.core.content.FileProvider

/**
 * Distinct FileProvider subclass so the manifest merger doesn't collide
 * with the provider declared by the embedded Godot engine AAR (same
 * androidx.core.content.FileProvider class name, different authority).
 */
class NexusFileProvider : FileProvider()
