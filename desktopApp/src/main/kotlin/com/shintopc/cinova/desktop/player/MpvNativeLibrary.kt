package com.shintopc.cinova.desktop.player

import com.sun.jna.Library
import com.sun.jna.Pointer

interface MpvNativeLibrary : Library {
    fun mpv_create(): Pointer?
    fun mpv_initialize(ctx: Pointer): Int
    fun mpv_request_log_messages(ctx: Pointer, minLevel: String): Int
    fun mpv_destroy(ctx: Pointer)
    fun mpv_command(ctx: Pointer, args: Array<String>): Int
    fun mpv_set_option_string(ctx: Pointer, name: String, value: String): Int
    fun mpv_get_property_string(ctx: Pointer, name: String): Pointer?
    fun mpv_free(data: Pointer?)
    fun mpv_observe_property(ctx: Pointer, replyUserData: Long, name: String, format: Int): Int
    fun mpv_wait_event(ctx: Pointer, timeout: Double): Pointer?
    fun mpv_event_name(eventId: Int): String?
    fun mpv_error_string(error: Int): String?
}
