package com.igalia.wolvic.ui.widgets;

import android.graphics.Bitmap;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLUtils;
import android.view.Surface;

import android.content.res.Resources;

import com.igalia.wolvic.R;

import java.nio.ByteBuffer;
import java.util.Scanner;
import static android.opengl.EGL14.*;
import static android.opengl.GLES30.*;

final class StereoRenderer implements AutoCloseable {
    private static final String VERTEX =
            "#version 300 es\n" +
            "out vec2 uv; void main(){ vec2 p=vec2((gl_VertexID<<1)&2,gl_VertexID&2);" +
            "uv=vec2(p.x,1.0-p.y); gl_Position=vec4(p*2.0-1.0,0.,1.); }";
    private final EGLDisplay display = eglGetDisplay(EGL_DEFAULT_DISPLAY);
    private EGLSurface surface = EGL_NO_SURFACE;
    private EGLContext context = EGL_NO_CONTEXT;
    private final int[] textures = new int[2];
    private int program;

    void open(Resources resources, Surface target, int width, int height) {
        check(eglInitialize(display, null, 0, null, 0));
        EGLConfig[] configs = new EGLConfig[1];
        int[] attrs = {EGL_RENDERABLE_TYPE, 0x40, EGL_SURFACE_TYPE, EGL_WINDOW_BIT,
                EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8, EGL_ALPHA_SIZE, 8, EGL_NONE};
        check(eglChooseConfig(display, attrs, 0, configs, 0, 1, new int[1], 0) && configs[0] != null);
        context = eglCreateContext(display, configs[0], EGL_NO_CONTEXT,
                new int[]{EGL_CONTEXT_CLIENT_VERSION, 3, EGL_NONE}, 0);
        surface = eglCreateWindowSurface(display, configs[0], target, new int[]{EGL_NONE}, 0);
        check(surface != EGL_NO_SURFACE && context != EGL_NO_CONTEXT && eglMakeCurrent(display, surface, surface, context));
        glViewport(0, 0, width, height);
        program = glCreateProgram();
        attach(GL_VERTEX_SHADER, VERTEX);
        try (Scanner source = new Scanner(resources.openRawResource(R.raw.cinema_stereo), "UTF-8")) {
            attach(GL_FRAGMENT_SHADER, source.useDelimiter("\\A").next());
        }
        glLinkProgram(program);
        int[] status = new int[1];
        glGetProgramiv(program, GL_LINK_STATUS, status, 0);
        if (status[0] == 0) throw new IllegalStateException(glGetProgramInfoLog(program));
        glUseProgram(program);
        glGenTextures(2, textures, 0);
        for (int i = 0; i < 2; i++) {
            glActiveTexture(GL_TEXTURE0 + i);
            glBindTexture(GL_TEXTURE_2D, textures[i]);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
            glUniform1i(glGetUniformLocation(program, i == 0 ? "imageTex" : "depthTex"), i);
        }
    }

    private void attach(int type, String src) {
        int shader = glCreateShader(type);
        glShaderSource(shader, src);
        glCompileShader(shader);
        int[] status = new int[1];
        glGetShaderiv(shader, GL_COMPILE_STATUS, status, 0);
        if (status[0] == 0) throw new IllegalStateException(glGetShaderInfoLog(shader));
        glAttachShader(program, shader);
        glDeleteShader(shader);
    }

    void draw(Bitmap image, ByteBuffer depth, DepthProfile profile, float strength, float plane, float foregroundGain, int quality) {
        glActiveTexture(GL_TEXTURE0);
        GLUtils.texImage2D(GL_TEXTURE_2D, 0, image, 0);
        glActiveTexture(GL_TEXTURE1);
        glPixelStorei(GL_UNPACK_ALIGNMENT, 1);
        glTexImage2D(GL_TEXTURE_2D, 0, GL_R8, profile.width, profile.height,
                0, GL_RED, GL_UNSIGNED_BYTE, depth);
        glUniform1f(glGetUniformLocation(program, "shift"), strength);
        glUniform1f(glGetUniformLocation(program, "plane"), plane);
        glUniform1f(glGetUniformLocation(program, "foregroundGain"), foregroundGain);
        glUniform1i(glGetUniformLocation(program, "quality"), quality);
        glDrawArrays(GL_TRIANGLES, 0, 3);
        check(glGetError() == GL_NO_ERROR && eglSwapBuffers(display, surface));
    }

    private static void check(boolean ok) {
        if (!ok) throw new IllegalStateException("Stereo EGL " + eglGetError());
    }

    @Override public void close() {
        eglMakeCurrent(display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
        if (surface != EGL_NO_SURFACE) eglDestroySurface(display, surface);
        if (context != EGL_NO_CONTEXT) eglDestroyContext(display, context);
        eglReleaseThread();
    }
}
