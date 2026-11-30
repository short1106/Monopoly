package de.aprillerngruppe.kalender;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.View;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.TemporalAdjusters;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Monatsansicht: Montag und Dienstag (Treffen) sind hervorgehoben, farbige Punkte zeigen,
 * was an einem Tag ansteht, Häkchen und Kreuze zeigen die Anwesenheit.
 */
public class MonthView extends View {

    public interface OnDaySelected {
        void onDay(LocalDate day);
    }

    private static final String[] HEAD = {"mo", "di", "mi", "do", "fr", "sa", "so"};

    private YearMonth month = YearMonth.now();
    private LocalDate selected = LocalDate.now();
    private Map<LocalDate, List<Integer>> dots = new HashMap<>();
    private Map<LocalDate, Boolean> attendance = new HashMap<>(); // true = da, false = verpasst
    private OnDaySelected listener;

    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final boolean dark;

    private float cell, headH;
    private LocalDate gridStart;
    private int rows;

    public MonthView(Context c) {
        super(c);
        dark = (c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        text.setTextAlign(Paint.Align.CENTER);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(Ui.dp(c, 2));
        setClickable(true);
    }

    public void setData(YearMonth month, LocalDate selected, Map<LocalDate, List<Integer>> dots,
                        Map<LocalDate, Boolean> attendance) {
        this.month = month;
        this.selected = selected;
        this.dots = dots;
        this.attendance = attendance;
        computeGrid();
        requestLayout();
        invalidate();
    }

    public void setOnDaySelected(OnDaySelected l) {
        listener = l;
    }

    private void computeGrid() {
        LocalDate first = month.atDay(1);
        gridStart = first.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        LocalDate last = month.atEndOfMonth();
        LocalDate gridEnd = last.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY));
        rows = (int) ((gridEnd.toEpochDay() - gridStart.toEpochDay() + 1) / 7);
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        if (gridStart == null) computeGrid();
        int w = MeasureSpec.getSize(widthSpec);
        cell = w / 7f;
        headH = Ui.dp(getContext(), 28);
        float rowH = cell * 0.95f;
        setMeasuredDimension(w, (int) (headH + rowH * rows));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int ink = dark ? Color.parseColor("#ECECEF") : Color.parseColor("#1D1D1F");
        int muted = dark ? Color.parseColor("#6E6E76") : Color.parseColor("#B0B0B6");
        float rowH = cell * 0.95f;
        LocalDate today = LocalDate.now();

        text.setTypeface(Typeface.DEFAULT_BOLD);
        text.setTextSize(Ui.dp(getContext(), 12));
        for (int i = 0; i < 7; i++) {
            text.setColor(i < 2 ? Ui.ACCENT : Ui.MUTED);
            canvas.drawText(HEAD[i], cell * i + cell / 2, headH * 0.7f, text);
        }

        for (int r = 0; r < rows; r++) {
            for (int col = 0; col < 7; col++) {
                LocalDate d = gridStart.plusDays(r * 7L + col);
                float left = col * cell, top = headH + r * rowH;
                float cx = left + cell / 2;
                boolean inMonth = YearMonth.from(d).equals(month);
                boolean meeting = Planner.isMeetingDay(d);

                // Treffen-Tage als weiche Kachel
                if (meeting && inMonth) {
                    float pad = Ui.dp(getContext(), 3);
                    rect.set(left + pad, top + pad, left + cell - pad, top + rowH - pad);
                    fill.setColor(Color.argb(dark ? 60 : 28, 91, 61, 245));
                    canvas.drawRoundRect(rect, Ui.dp(getContext(), 10), Ui.dp(getContext(), 10), fill);
                }

                float numY = top + rowH * 0.42f;
                float radius = Math.min(cell, rowH) * 0.24f;
                boolean isSel = d.equals(selected);
                if (isSel) {
                    fill.setColor(Ui.ACCENT);
                    canvas.drawCircle(cx, numY - radius * 0.35f, radius, fill);
                } else if (d.equals(today)) {
                    stroke.setColor(Ui.ACCENT);
                    canvas.drawCircle(cx, numY - radius * 0.35f, radius, stroke);
                }

                text.setTypeface(d.equals(today) || isSel ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
                text.setTextSize(Ui.dp(getContext(), 15));
                text.setColor(isSel ? Color.WHITE : (inMonth ? ink : muted));
                canvas.drawText(String.valueOf(d.getDayOfMonth()), cx, numY + Ui.dp(getContext(), 1), text);

                // Punkte für Einträge
                List<Integer> colors = dots.getOrDefault(d, Collections.emptyList());
                int n = Math.min(colors.size(), 4);
                float dotR = Ui.dp(getContext(), 3);
                float gap = dotR * 2.8f;
                float dotY = top + rowH * 0.74f;
                float startX = cx - (n - 1) * gap / 2f;
                for (int i = 0; i < n; i++) {
                    fill.setColor(inMonth ? colors.get(i) : muted);
                    canvas.drawCircle(startX + i * gap, dotY, dotR, fill);
                }

                // Anwesenheit
                Boolean att = attendance.get(d);
                if (att != null && inMonth) {
                    text.setTextSize(Ui.dp(getContext(), 11));
                    text.setTypeface(Typeface.DEFAULT_BOLD);
                    text.setColor(att ? Color.parseColor("#1F9D55") : Color.parseColor("#D64545"));
                    canvas.drawText(att ? "✓" : "✕", left + cell - Ui.dp(getContext(), 10), top + Ui.dp(getContext(), 15), text);
                }
            }
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (e.getAction() == MotionEvent.ACTION_UP) {
            float rowH = cell * 0.95f;
            int col = (int) (e.getX() / cell);
            int row = (int) ((e.getY() - headH) / rowH);
            if (e.getY() >= headH && col >= 0 && col < 7 && row >= 0 && row < rows) {
                LocalDate d = gridStart.plusDays(row * 7L + col);
                if (listener != null) listener.onDay(d);
                performClick();
            }
        }
        return true;
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }
}
