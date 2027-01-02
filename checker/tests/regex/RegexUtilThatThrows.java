// A user-defined RegexUtil method might have side effects before it throws an exception, so a
// `catch` block must not use a refinement that the call might have invalidated.

import java.util.regex.Pattern;

public class RegexUtilThatThrows {

  static String pattern = "";

  static class RegexUtil {

    static boolean isRegex(String s, int groups) {
      pattern = s;
      throw new RuntimeException();
    }

    static String asRegex(String s, int groups) {
      pattern = s;
      throw new RuntimeException();
    }
  }

  void isRegexThrows(String other) {
    pattern = "a*";
    try {
      RegexUtil.isRegex(other, 0);
    } catch (RuntimeException e) {
      // :: error: [argument]
      Pattern.compile(pattern);
    }
  }

  void asRegexThrows(String other) {
    pattern = "a*";
    try {
      RegexUtil.asRegex(other, 0);
    } catch (RuntimeException e) {
      // :: error: [argument]
      Pattern.compile(pattern);
    }
  }
}
