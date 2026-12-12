package com.phonecontrol.control;

import android.os.ParcelFileDescriptor;

interface IShellService {
    void destroy() = 16777114;
    ParcelFileDescriptor execStream(String cmd) = 1;
}
