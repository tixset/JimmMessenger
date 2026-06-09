package org.jimm.legacy.action;

public abstract class Action {
    public static final int ON_COMPLETE = 1;
    public static final int ON_CANCEL = 2;
    public static final int ON_ERROR = 3;
    public static final int ON_PROGRESS = 4;

    private ActionListener listener;

    public Action() {
    }

    public void setListener(ActionListener listener) {
        this.listener = listener;
    }

    public ActionListener getListener() {
        return this.listener;
    }

    public void notifyListener(int code, Object result) {
        if (this.listener != null) {
            this.listener.actionCompleted(this, code, result);
        }
    }

    public void notifyListener(int code) {
        notifyListener(code, null);
    }

    public void cancel() {
        notifyListener(ON_CANCEL);
    }

    public void error(Throwable ex) {
        notifyListener(ON_ERROR, ex);
    }

    public void complete(Object result) {
        notifyListener(ON_COMPLETE, result);
    }

    public void complete() {
        complete(null);
    }

    public void progress(String message) {
        notifyListener(ON_PROGRESS, message);
    }
}
