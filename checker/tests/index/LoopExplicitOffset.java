// The Upper Bound Checker must treat an upper bound annotation that a programmer writes, such as
// `@LTLengthOf(value = "s", offset = "0")`, just like the equivalent annotation that the checker
// computes, such as `@LTLengthOf("s")`.  Otherwise, values with the same meaning would differ, and
// dataflow analysis of the outer loop would iterate enough to widen the type of `j` to
// `@UpperBoundUnknown`.

import org.checkerframework.checker.index.qual.LTEqLengthOf;
import org.checkerframework.checker.index.qual.LTLengthOf;
import org.checkerframework.checker.index.qual.NonNegative;

public class LoopExplicitOffset {
  static void zeroOffset(String s, @LTLengthOf(value = "#1", offset = "0") @NonNegative int p) {
    @LTEqLengthOf("s") int start = 0;
    int i = s.indexOf('x');
    while (i != -1) {
      if (i == s.length() - 1) {
        s.substring(start, i + 1);
        start = i + 1;
        break;
      }
      switch (s.charAt(i + 1)) {
        case 'a' -> {
          s.substring(start, i);
          start = i + 2;
        }
        case 'b' -> {
          s.substring(start, i);
          start = i + 2;
        }
        case 'c' -> {
          s.substring(start, i);
          start = i + 2;
        }
        case 'd' -> {
          s.substring(start, i);
          start = i + 2;
        }
        case 'e' -> {
          s.substring(start, i);
          char octalChar = 0;
          int j = p;
          while (j < Math.min(i + 4, s.length())) {
            int digit = Character.digit(s.charAt(j), 8);
            if (digit == -1) {
              break;
            }
            int newValue = (octalChar * 8) + digit;
            if (newValue > 0xFF) {
              break;
            }
            octalChar = (char) newValue;
            j++;
          }
          start = j;
        }
        default -> {
          s.substring(start, i);
          start = i + 1;
        }
      }
      i = s.indexOf('x', start);
    }
  }

  static void negativeOneOffset(
      String s, @LTLengthOf(value = "#1", offset = "-1") @NonNegative int p) {
    @LTEqLengthOf("s") int start = 0;
    int i = s.indexOf('x');
    while (i != -1) {
      if (i == s.length() - 1) {
        s.substring(start, i + 1);
        start = i + 1;
        break;
      }
      switch (s.charAt(i + 1)) {
        case 'a' -> {
          s.substring(start, i);
          start = i + 2;
        }
        case 'b' -> {
          s.substring(start, i);
          start = i + 2;
        }
        case 'c' -> {
          s.substring(start, i);
          start = i + 2;
        }
        case 'd' -> {
          s.substring(start, i);
          start = i + 2;
        }
        case 'e' -> {
          s.substring(start, i);
          char octalChar = 0;
          int j = p;
          while (j < Math.min(i + 4, s.length())) {
            int digit = Character.digit(s.charAt(j), 8);
            if (digit == -1) {
              break;
            }
            int newValue = (octalChar * 8) + digit;
            if (newValue > 0xFF) {
              break;
            }
            octalChar = (char) newValue;
            j++;
          }
          start = j;
        }
        default -> {
          s.substring(start, i);
          start = i + 1;
        }
      }
      i = s.indexOf('x', start);
    }
  }
}
