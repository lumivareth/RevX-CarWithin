package com.example.carwithin;

import android.graphics.Bitmap;
import android.graphics.SurfaceTexture;
import android.opengl.*;
import android.os.Handler;
import android.os.Looper;
import android.view.Surface;
import java.nio.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Sender-thread-only Bitmap upload to the encoder. No CPU RGB-to-YUV conversion. */
final class GpuEncoderSurface implements AutoCloseable {
    private static final String VERTEX_SHADER = "attribute vec2 aPosition;attribute vec2 aUv;uniform mat4 uTransform;"
        + "varying vec2 vUv;void main(){gl_Position=vec4(aPosition,0.0,1.0);vUv=(uTransform*vec4(aUv,0.0,1.0)).xy;}";
    private static final float[] IDENTITY = {1,0,0,0, 0,1,0,0, 0,0,1,0, 0,0,0,1};
    private record TextureProgram(int program, int texture, int target, int position, int uv, int sampler, int transform) {}

    private final Surface input;
    private final int width,height;
    private EGLDisplay display=EGL14.EGL_NO_DISPLAY;
    private EGLContext context=EGL14.EGL_NO_CONTEXT;
    private EGLSurface window=EGL14.EGL_NO_SURFACE;
    private TextureProgram bitmapProgram;
    private TextureProgram videoProgram;
    private SurfaceTexture videoTexture;
    private Surface videoSurface;
    private final AtomicBoolean videoFramePending = new AtomicBoolean();
    private final float[] videoTransform = new float[16];
    private final FloatBuffer videoVertices = vertices(new float[]{-1,-1,0,0, 1,-1,1,0, -1,1,0,1, 1,1,1,1});
    private long videoTimestampNs = Long.MIN_VALUE;
    private boolean textureReady;
    private final FloatBuffer vertices = vertices(new float[]{-1,-1,0,1, 1,-1,1,1, -1,1,0,0, 1,1,1,0});
    GpuEncoderSurface(Surface input,int width,int height) {
        this.input=input;this.width=width;this.height=height;
        try {
            display=EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
            int[] versions=new int[2];
            require(display!=EGL14.EGL_NO_DISPLAY && EGL14.eglInitialize(display,versions,0,versions,1),"eglInitialize");
            int[] attributes={EGL14.EGL_RED_SIZE,8,EGL14.EGL_GREEN_SIZE,8,EGL14.EGL_BLUE_SIZE,8,EGL14.EGL_ALPHA_SIZE,8,
                EGL14.EGL_RENDERABLE_TYPE,EGL14.EGL_OPENGL_ES2_BIT,EGL14.EGL_SURFACE_TYPE,EGL14.EGL_WINDOW_BIT,0x3142,1,EGL14.EGL_NONE};
            EGLConfig[] configs=new EGLConfig[1];int[] count=new int[1];
            require(EGL14.eglChooseConfig(display,attributes,0,configs,0,1,count,0) && count[0]>0,"eglChooseConfig(recordable)");
            context=EGL14.eglCreateContext(display,configs[0],EGL14.EGL_NO_CONTEXT,new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION,2,EGL14.EGL_NONE},0);
            require(context!=EGL14.EGL_NO_CONTEXT,"eglCreateContext");
            window=EGL14.eglCreateWindowSurface(display,configs[0],input,new int[]{EGL14.EGL_NONE},0);
            require(window!=EGL14.EGL_NO_SURFACE && EGL14.eglMakeCurrent(display,window,window,context),"eglMakeCurrent");
            bitmapProgram = textureProgram(GLES20.GL_TEXTURE_2D, "", "sampler2D");
            checkGl("setup");
        } catch(RuntimeException e){close();throw e;}
    }
    Surface createVideoSurface() {
        videoProgram = textureProgram(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
            "#extension GL_OES_EGL_image_external : require\n", "samplerExternalOES");
        checkGl("video texture setup");
        videoTexture = new SurfaceTexture(videoProgram.texture());
        videoTexture.setOnFrameAvailableListener(texture -> videoFramePending.set(true), new Handler(Looper.getMainLooper()));
        videoSurface = new Surface(videoTexture);
        return videoSurface;
    }

    boolean hasFreshVideoFrame() { return videoFramePending.get(); }
    long videoTimestampNs() { return videoTimestampNs; }

    boolean latchVideoFrame() {
        if (!videoFramePending.getAndSet(false)) return false;
        videoTexture.updateTexImage();
        long timestamp = videoTexture.getTimestamp();
        if (timestamp == videoTimestampNs) return false;
        videoTimestampNs = timestamp;
        videoTexture.getTransformMatrix(videoTransform);
        return true;
    }

    void submitVideo(long ptsUs) {
        bind(videoProgram);
        draw(videoProgram, videoVertices, videoTransform, ptsUs);
    }

    void submit(Bitmap bitmap,long ptsUs,boolean changed) {
        bind(bitmapProgram);
        if(!textureReady){GLUtils.texImage2D(GLES20.GL_TEXTURE_2D,0,bitmap,0);textureReady=true;}
        else if(changed)GLUtils.texSubImage2D(GLES20.GL_TEXTURE_2D,0,0,0,bitmap);
        draw(bitmapProgram, vertices, IDENTITY, ptsUs);
    }

    private void bind(TextureProgram texture) {
        GLES20.glViewport(0,0,width,height);
        GLES20.glUseProgram(texture.program());
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(texture.target(),texture.texture());
    }

    private void draw(TextureProgram texture, FloatBuffer coordinates, float[] transform, long ptsUs) {
        GLES20.glUniform1i(texture.sampler(),0);
        GLES20.glUniformMatrix4fv(texture.transform(),1,false,transform,0);
        coordinates.position(0);GLES20.glVertexAttribPointer(texture.position(),2,GLES20.GL_FLOAT,false,16,coordinates);GLES20.glEnableVertexAttribArray(texture.position());
        coordinates.position(2);GLES20.glVertexAttribPointer(texture.uv(),2,GLES20.GL_FLOAT,false,16,coordinates);GLES20.glEnableVertexAttribArray(texture.uv());
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP,0,4);checkGl("draw");
        require(EGLExt.eglPresentationTimeANDROID(display,window,ptsUs*1000),"eglPresentationTimeANDROID");
        require(EGL14.eglSwapBuffers(display,window),"eglSwapBuffers");
    }

    private static FloatBuffer vertices(float[] data) {
        FloatBuffer buffer = ByteBuffer.allocateDirect(data.length * Float.BYTES).order(ByteOrder.nativeOrder()).asFloatBuffer();
        buffer.put(data);
        buffer.position(0);
        return buffer;
    }

    private static TextureProgram textureProgram(int target, String extension, String samplerType) {
        String fragment = extension + "precision mediump float;uniform " + samplerType
            + " uTexture;varying vec2 vUv;void main(){gl_FragColor=texture2D(uTexture,vUv);}";
        int vertexShader = shader(GLES20.GL_VERTEX_SHADER, VERTEX_SHADER);
        int fragmentShader = 0;
        int program = 0;
        try {
            fragmentShader = shader(GLES20.GL_FRAGMENT_SHADER, fragment);
            program = GLES20.glCreateProgram();
            GLES20.glAttachShader(program, vertexShader);
            GLES20.glAttachShader(program, fragmentShader);
            GLES20.glLinkProgram(program);
            int[] result = new int[1];
            GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, result, 0);
            require(result[0] != 0, "GL link: " + GLES20.glGetProgramInfoLog(program));
            GLES20.glGenTextures(1, result, 0);
            int texture = result[0];
            GLES20.glBindTexture(target, texture);
            GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
            return new TextureProgram(program, texture, target,
                GLES20.glGetAttribLocation(program, "aPosition"), GLES20.glGetAttribLocation(program, "aUv"),
                GLES20.glGetUniformLocation(program, "uTexture"), GLES20.glGetUniformLocation(program, "uTransform"));
        } catch (RuntimeException error) {
            if (program != 0) GLES20.glDeleteProgram(program);
            throw error;
        } finally {
            GLES20.glDeleteShader(vertexShader);
            if (fragmentShader != 0) GLES20.glDeleteShader(fragmentShader);
        }
    }

    private static void delete(TextureProgram texture) {
        if (texture == null) return;
        GLES20.glDeleteTextures(1, new int[]{texture.texture()}, 0);
        GLES20.glDeleteProgram(texture.program());
    }
    private static int shader(int kind,String text) {
        int shader=GLES20.glCreateShader(kind);GLES20.glShaderSource(shader,text);GLES20.glCompileShader(shader);
        int[] compiled=new int[1];GLES20.glGetShaderiv(shader,GLES20.GL_COMPILE_STATUS,compiled,0);
        if(compiled[0]==0){String reason=GLES20.glGetShaderInfoLog(shader);GLES20.glDeleteShader(shader);throw new IllegalStateException("GL shader: "+reason);}
        return shader;
    }
    private static void require(boolean ok,String operation){if(!ok)throw new IllegalStateException(operation+" failed");}
    private static void checkGl(String operation){int error=GLES20.glGetError();if(error!=GLES20.GL_NO_ERROR)throw new IllegalStateException(operation+" GL=0x"+Integer.toHexString(error));}
    public void close() {
        if (videoSurface != null) videoSurface.release();
        if (videoTexture != null) videoTexture.release();
        if(display!=EGL14.EGL_NO_DISPLAY){
            if(context!=EGL14.EGL_NO_CONTEXT && window!=EGL14.EGL_NO_SURFACE && EGL14.eglMakeCurrent(display,window,window,context)){
                delete(videoProgram);
                delete(bitmapProgram);
            }
            EGL14.eglMakeCurrent(display,EGL14.EGL_NO_SURFACE,EGL14.EGL_NO_SURFACE,EGL14.EGL_NO_CONTEXT);
            if(window!=EGL14.EGL_NO_SURFACE)EGL14.eglDestroySurface(display,window);
            if(context!=EGL14.EGL_NO_CONTEXT)EGL14.eglDestroyContext(display,context);
            EGL14.eglReleaseThread();EGL14.eglTerminate(display);
        }
        window=EGL14.EGL_NO_SURFACE;context=EGL14.EGL_NO_CONTEXT;display=EGL14.EGL_NO_DISPLAY;textureReady=false;
        input.release();
    }
}
