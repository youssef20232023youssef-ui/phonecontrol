# MCP tools
READ: get_device_info, take_screenshot, get_ui_tree, read_notifications, list_apps, get_clipboard, fs_list/stat/read
INPUT: tap, double_tap, long_press, swipe, scroll, type_text, press_key, set_clipboard, copy_text, paste_text, open_app, close_app, open_url, fs_write/mkdir/delete
SYSTEM: shell_exec (disabled by default; always asks unless the owner double-confirmed "no ask"; blocklist applies)
DISPLAY (always allowed, rate-limited): say_to_user, set_robot_message, set_robot_state, wait
Coordinates: screen pixels, origin top-left, current orientation. take_screenshot returns scale_factor (screen/image); pass coordinate_space="screenshot" to auto-scale. element_id values come from the latest get_ui_tree.
Errors are returned as `isError: true` with a plain-English reason (e.g. owner denied, timeout, backend missing).
