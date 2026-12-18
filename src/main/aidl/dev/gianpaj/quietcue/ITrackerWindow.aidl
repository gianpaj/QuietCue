package dev.gianpaj.quietcue;

interface ITrackerWindow {
    boolean openWindow() = 0;
    boolean restore() = 1;
    void destroy() = 16777114;
}
