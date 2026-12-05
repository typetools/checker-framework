import com.google.errorprone.annotations.FormatMethod;

/**
 * Error Prone's {@code @FormatMethod} is an alias for the Format String Checker's {@code
 * FormatMethod}.
 */
public class ErrorProneFormatMethod {

  @FormatMethod
  static String log(String format, Object... args) {
    // This call is legal because log is a format method that forwards its arguments.
    return String.format(format, args);
  }

  void callLog() {
    log("%d", 42);
    log("%d", "not a number");
  }
}
