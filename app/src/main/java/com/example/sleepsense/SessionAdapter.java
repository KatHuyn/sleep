package com.example.sleepsense;

import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.constraintlayout.widget.ConstraintLayout;
import androidx.recyclerview.widget.RecyclerView;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class SessionAdapter extends RecyclerView.Adapter<SessionAdapter.SessionViewHolder> {

    private final Context context;
    private final List<SleepSession> sessionList;
    private final OnSessionDeleteListener deleteListener;

    public interface OnSessionDeleteListener {
        void onSessionDelete(long sessionId, int position);
    }

    public static class SleepSession {
        long id;
        long startTime;
        long endTime;
        // Score is no longer needed here

        public SleepSession(long id, long startTime, long endTime) {
            this.id = id;
            this.startTime = startTime;
            this.endTime = endTime;
        }
    }

    public SessionAdapter(Context context, List<SleepSession> sessionList, OnSessionDeleteListener deleteListener) {
        this.context = context;
        this.sessionList = sessionList;
        this.deleteListener = deleteListener;
    }

    @NonNull
    @Override
    public SessionViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(context).inflate(R.layout.list_item_session, parent, false);
        return new SessionViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull SessionViewHolder holder, int position) {
        SleepSession session = sessionList.get(position);

        SimpleDateFormat dateFormat = new SimpleDateFormat("EEEE, dd MMMM", Locale.getDefault());
        SimpleDateFormat timeFormat = new SimpleDateFormat("HH:mm", Locale.getDefault());

        holder.dateTextView.setText(dateFormat.format(new Date(session.startTime)));

        String timeRange = timeFormat.format(new Date(session.startTime)) + " - " + (session.endTime > 0 ? timeFormat.format(new Date(session.endTime)) : "--:--");
        holder.timeTextView.setText(timeRange);

        holder.mainContent.setOnClickListener(v -> {
            Intent intent = new Intent(context, ResultsActivity.class);
            intent.putExtra("SESSION_ID", session.id);
            context.startActivity(intent);
        });

        holder.deleteButton.setOnClickListener(v -> {
            new AlertDialog.Builder(context)
                    .setTitle("Xóa phiên ngủ")
                    .setMessage("Bạn có chắc chắn muốn xóa vĩnh viễn phiên ngủ này không?")
                    .setPositiveButton("Xóa", (dialog, which) -> {
                        deleteListener.onSessionDelete(session.id, position);
                    })
                    .setNegativeButton("Hủy", null)
                    .show();
        });
    }

    @Override
    public int getItemCount() {
        return sessionList.size();
    }

    static class SessionViewHolder extends RecyclerView.ViewHolder {
        TextView dateTextView;
        TextView timeTextView;
        ImageButton deleteButton;
        ConstraintLayout mainContent;

        public SessionViewHolder(@NonNull View itemView) {
            super(itemView);
            dateTextView = itemView.findViewById(R.id.sessionDateTextView);
            timeTextView = itemView.findViewById(R.id.sessionTimeTextView);
            deleteButton = itemView.findViewById(R.id.deleteButton);
            mainContent = itemView.findViewById(R.id.mainContent);
        }
    }
}