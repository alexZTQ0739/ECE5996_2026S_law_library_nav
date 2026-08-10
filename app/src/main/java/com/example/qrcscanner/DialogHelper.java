package com.example.qrcscanner;

import android.content.Context;

import androidx.appcompat.app.AlertDialog;

public class DialogHelper {

    public static void showResult(Context context, String content) {
        new AlertDialog.Builder(context)
                .setTitle("Result")
                .setMessage(content)
                .setPositiveButton("OK", (d, i) -> d.dismiss())
                .show();
    }
}
