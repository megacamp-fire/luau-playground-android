package org.devartaqua.luauplayground;

import android.content.Context;
import android.opengl.GLSurfaceView;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;

final class CubeSurfaceView extends GLSurfaceView {
    interface PartSelectionListener {
        void onSelected(int index);
    }

    private final CubeRenderer renderer;
    private final ScaleGestureDetector scaleDetector;
    private float yaw = 0.72f;
    private float pitch = 0.58f;
    private float distance = 12.0f;
    private float previousX;
    private float previousY;
    private float downX;
    private float downY;
    private float targetX;
    private float targetY;
    private float targetZ;
    private PartSelectionListener selectionListener;

    CubeSurfaceView(Context context) {
        super(context);
        setEGLConfigChooser(8, 8, 8, 8, 16, 0);
        setEGLContextClientVersion(2);
        setZOrderMediaOverlay(true);
        renderer = new CubeRenderer();
        setRenderer(renderer);
        setRenderMode(GLSurfaceView.RENDERMODE_WHEN_DIRTY);
        requestRender();
        scaleDetector = new ScaleGestureDetector(context,
                new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                    @Override
                    public boolean onScale(ScaleGestureDetector detector) {
                        distance = Math.max(3.0f, Math.min(50.0f,
                                distance / detector.getScaleFactor()));
                        updateCamera();
                        return true;
                    }
                });
    }

    void setParts(float[] parts) {
        renderer.setParts(parts);
        renderer.setSelectedIndex(-1);
        frameAll();
    }

    void updateParts(float[] parts) {
        renderer.setParts(parts);
        requestRender();
    }

    int getPartCount() {
        return renderer.getPartCount();
    }

    int getRenderedFrameCount() {
        return renderer.getRenderedFrameCount();
    }

    int getRenderedPartCount() {
        return renderer.getRenderedPartCount();
    }

    int getLastGlError() {
        return renderer.getLastGlError();
    }

    void setOnPartSelectionListener(PartSelectionListener listener) {
        selectionListener = listener;
    }

    void setSelectedIndex(int index) {
        renderer.setSelectedIndex(index);
        requestRender();
    }

    void frameAll() {
        float[] center = renderer.frameAll();
        targetX = center[0];
        targetY = center[1];
        targetZ = center[2];
        distance = center[3];
        yaw = 0.72f;
        pitch = 0.58f;
        updateCamera();
    }

    void resetCamera() {
        yaw = 0.72f;
        pitch = 0.58f;
        distance = 12.0f;
        targetX = targetY = targetZ = 0;
        renderer.resetCamera();
        requestRender();
    }

    float[] getCameraState() {
        return new float[]{yaw, pitch, distance, targetX, targetY, targetZ};
    }

    void setCameraState(float[] state) {
        if (state == null || state.length != 6) return;
        yaw = state[0];
        pitch = state[1];
        distance = Math.max(3.0f, Math.min(50.0f, state[2]));
        targetX = state[3];
        targetY = state[4];
        targetZ = state[5];
        updateCamera();
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        scaleDetector.onTouchEvent(event);
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                previousX = event.getX();
                previousY = event.getY();
                downX = previousX;
                downY = previousY;
                return true;
            case MotionEvent.ACTION_POINTER_DOWN:
                previousX = event.getX();
                previousY = event.getY();
                return true;
            case MotionEvent.ACTION_MOVE:
                if (event.getPointerCount() == 1) {
                    float x = event.getX();
                    float y = event.getY();
                    yaw -= (x - previousX) * 0.008f;
                    pitch += (y - previousY) * 0.008f;
                    previousX = x;
                    previousY = y;
                    updateCamera();
                }
                return true;
            case MotionEvent.ACTION_UP:
                if (Math.abs(event.getX() - downX) < 12
                        && Math.abs(event.getY() - downY) < 12
                        && selectionListener != null) {
                    selectionListener.onSelected(renderer.pickPart(event.getX(), event.getY(),
                            getWidth(), getHeight()));
                }
                performClick();
                return true;
            case MotionEvent.ACTION_CANCEL:
                performClick();
                return true;
            default:
                return true;
        }
    }

    @Override
    public boolean performClick() {
        super.performClick();
        return true;
    }

    private void updateCamera() {
        renderer.setCamera(yaw, pitch, distance, targetX, targetY, targetZ);
        requestRender();
    }
}
