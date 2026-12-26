package dev.mursal.phoneagent;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class Terminal {
  record Question(String text, List<String> choices, int selected) {}

  private enum State { TEXT, ESCAPE, CHARSET, SEQUENCE, STRING, STRING_END }

  static final int COLUMNS = 100;
  static final int ROWS = 60;

  private static final int KEPT_LINES = 200;
  private static final Pattern POINTER = Pattern.compile("^(\\s*❯ +)(\\S.*)$");
  private static final Pattern CONFIRM_HINT = Pattern.compile("enter to (confirm|select|continue)", Pattern.CASE_INSENSITIVE);
  private static final Pattern YES_OR_NO = Pattern.compile("[\\[(]y/n[\\])]\\s*[:?]?$", Pattern.CASE_INSENSITIVE);

  private final int[][] cells = new int[ROWS][COLUMNS];
  private final Deque<String> scrolled = new ArrayDeque<>();
  private final StringBuilder parameters = new StringBuilder();
  private State state = State.TEXT;
  private int row;
  private int column;
  private int savedRow;
  private int savedColumn;

  Terminal() {
    clear();
  }

  synchronized void clear() {
    for (int[] line : cells) Arrays.fill(line, ' ');
    scrolled.clear();
    state = State.TEXT;
    row = column = savedRow = savedColumn = 0;
  }

  synchronized void print(String output) {
    output.codePoints().forEach(this::accept);
  }

  synchronized String text() {
    return String.join("\n", lines()).replaceFirst("^(\\s*\\n)+", "");
  }

  synchronized Question question() {
    List<String> lines = lines();
    for (int position = lines.size() - 1; position >= 0; position--) {
      Matcher pointer = POINTER.matcher(lines.get(position));
      if (pointer.matches() && confirmHintFollows(lines, position)) return menuAt(lines, position, pointer.group(1).length());
    }
    String last = lines.isEmpty() ? "" : lines.get(lines.size() - 1).strip();
    return YES_OR_NO.matcher(last).find() ? new Question(last, List.of(), -1) : null;
  }

  private static boolean confirmHintFollows(List<String> lines, int position) {
    return lines.subList(position, lines.size()).stream().anyMatch(line -> CONFIRM_HINT.matcher(line).find());
  }

  private static Question menuAt(List<String> lines, int pointer, int indent) {
    int first = pointer;
    while (first > 0 && isChoice(lines.get(first - 1), indent)) first--;
    int last = pointer;
    while (last + 1 < lines.size() && isChoice(lines.get(last + 1), indent)) last++;
    List<String> choices = new ArrayList<>();
    for (int position = first; position <= last; position++) choices.add(lines.get(position).substring(indent).strip());
    int title = first - 1;
    while (title >= 0 && lines.get(title).isBlank()) title--;
    return new Question(title < 0 ? "" : lines.get(title).strip(), choices, pointer - first);
  }

  private static boolean isChoice(String line, int indent) {
    return line.length() > indent && line.substring(0, indent).isBlank() && line.charAt(indent) != ' ';
  }

  private List<String> lines() {
    List<String> lines = new ArrayList<>(scrolled);
    for (int[] line : cells) lines.add(new String(line, 0, COLUMNS).stripTrailing());
    while (!lines.isEmpty() && lines.get(lines.size() - 1).isEmpty()) lines.remove(lines.size() - 1);
    return lines;
  }

  private void accept(int next) {
    switch (state) {
      case TEXT -> acceptText(next);
      case ESCAPE -> acceptEscape(next);
      case CHARSET, STRING_END -> state = State.TEXT;
      case SEQUENCE -> {
        if (next >= '@' && next <= '~') {
          state = State.TEXT;
          if (parameters.length() == 0 || "?<=>".indexOf(parameters.charAt(0)) < 0) apply(next);
        } else {
          parameters.appendCodePoint(next);
        }
      }
      case STRING -> {
        if (next == 0x07) state = State.TEXT;
        if (next == 0x1b) state = State.STRING_END;
      }
    }
  }

  private void acceptText(int next) {
    switch (next) {
      case 0x1b -> state = State.ESCAPE;
      case '\r' -> column = 0;
      case '\n' -> nextLine();
      case '\b' -> column = Math.max(0, column - 1);
      case '\t' -> column = Math.min(COLUMNS - 1, (column / 8 + 1) * 8);
      default -> {
        if (next < ' ' || next == 0x7f) return;
        if (column == COLUMNS) {
          column = 0;
          nextLine();
        }
        cells[row][column++] = next;
      }
    }
  }

  private void acceptEscape(int next) {
    state = State.TEXT;
    switch (next) {
      case '[' -> {
        parameters.setLength(0);
        state = State.SEQUENCE;
      }
      case ']', 'P', '_', '^' -> state = State.STRING;
      case '(', ')' -> state = State.CHARSET;
      case '7' -> {
        savedRow = row;
        savedColumn = column;
      }
      case '8' -> {
        row = savedRow;
        column = savedColumn;
      }
      default -> {}
    }
  }

  private void apply(int command) {
    switch (command) {
      case 'A' -> row = Math.max(0, row - number(0, 1));
      case 'B' -> row = Math.min(ROWS - 1, row + number(0, 1));
      case 'C' -> column = Math.min(COLUMNS - 1, column + number(0, 1));
      case 'D' -> column = Math.max(0, Math.min(column, COLUMNS - 1) - number(0, 1));
      case 'G' -> column = Math.min(COLUMNS, number(0, 1)) - 1;
      case 'd' -> row = Math.min(ROWS, number(0, 1)) - 1;
      case 'H', 'f' -> {
        row = Math.min(ROWS, number(0, 1)) - 1;
        column = Math.min(COLUMNS, number(1, 1)) - 1;
      }
      case 'r' -> row = column = 0;
      case 'J' -> eraseScreen(number(0, 0));
      case 'K' -> eraseLine(number(0, 0));
      default -> {}
    }
  }

  private void eraseScreen(int mode) {
    if (mode == 0) eraseLine(0);
    if (mode == 1) eraseLine(1);
    int from = mode == 0 ? row + 1 : 0;
    int to = mode == 1 ? row : ROWS;
    for (int line = from; line < to; line++) Arrays.fill(cells[line], ' ');
  }

  private void eraseLine(int mode) {
    int from = mode == 0 ? Math.min(column, COLUMNS) : 0;
    int to = mode == 1 ? Math.min(column + 1, COLUMNS) : COLUMNS;
    Arrays.fill(cells[row], from, to, ' ');
  }

  private void nextLine() {
    if (row < ROWS - 1) {
      row++;
      return;
    }
    scrolled.add(new String(cells[0], 0, COLUMNS).stripTrailing());
    if (scrolled.size() > KEPT_LINES) scrolled.remove();
    int[] recycled = cells[0];
    System.arraycopy(cells, 1, cells, 0, ROWS - 1);
    Arrays.fill(recycled, ' ');
    cells[ROWS - 1] = recycled;
  }

  private int number(int position, int fallback) {
    String[] numbers = parameters.toString().split(";", -1);
    try {
      int value = Integer.parseInt(numbers[position]);
      return fallback == 1 ? Math.max(1, value) : value;
    } catch (ArrayIndexOutOfBoundsException | NumberFormatException missing) {
      return fallback;
    }
  }
}
