// A user-defined format-checking method might have side effects before it throws an exception, so a
// `catch` block must not use a refinement that the call might have invalidated.

import java.text.MessageFormat;
import org.checkerframework.checker.i18nformatter.qual.I18nChecksFormat;
import org.checkerframework.checker.i18nformatter.qual.I18nConversionCategory;
import org.checkerframework.checker.i18nformatter.qual.I18nValidFormat;

public class FormatCheckThatThrows {

  String format = "";

  @I18nChecksFormat
  boolean myHasFormat(String s, I18nConversionCategory... categories) {
    format = s;
    throw new RuntimeException();
  }

  @I18nValidFormat
  boolean myIsFormat(String s) {
    format = s;
    throw new RuntimeException();
  }

  void hasFormatThrows(String other) {
    format = "{0}";
    try {
      myHasFormat(other, I18nConversionCategory.GENERAL);
    } catch (RuntimeException e) {
      // :: error: [i18nformat.string]
      MessageFormat.format(format, "A");
    }
  }

  void isFormatThrows(String other) {
    format = "{0}";
    try {
      myIsFormat(other);
    } catch (RuntimeException e) {
      // :: error: [i18nformat.string]
      MessageFormat.format(format, "A");
    }
  }
}
