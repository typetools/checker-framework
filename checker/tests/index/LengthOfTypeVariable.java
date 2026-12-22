// Test that the Index Checker does not crash on a call to `length()` whose receiver's type is a
// type
// variable.

import org.checkerframework.checker.index.qual.LTEqLengthOf;
import org.checkerframework.checker.index.qual.SameLen;

public class LengthOfTypeVariable {

  <T extends String> void length(T t, String s) {
    @LTEqLengthOf("t") int x = t.length();
    // :: error: (assignment)
    @LTEqLengthOf("s") int y = t.length();
  }

  <T extends String> void newArray(T t, String s) {
    int @SameLen("t") [] a = new int[t.length()];
    // :: error: (assignment)
    int @SameLen("s") [] b = new int[t.length()];
  }

  <T extends String> void loop(T t) {
    for (int i = 0; i < t.length(); i++) {
      char c = t.charAt(i);
    }
  }
}
