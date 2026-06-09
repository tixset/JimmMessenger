package org.jimm.legacy.action;

public interface ActionListener {
    void actionCompleted(Action action, int code, Object result);
}
