// Test case for narrowing conversions to char.  Every char is @Unsigned, so a narrowing conversion
// to char yields an @Unsigned value, whatever the signedness of the value that it converts.

import org.checkerframework.checker.signedness.qual.Signed;
import org.checkerframework.checker.signedness.qual.SignedPositive;
import org.checkerframework.checker.signedness.qual.Unsigned;

public class NarrowingToChar {
  void assignConstant() {
    char c = 65535;
    char d = 65;
    Character boxed = 65;
    Character boxed2 = 65535;
  }

  void cast(@SignedPositive int sp, @Signed int s, @Unsigned int u, @Signed long l) {
    char c1 = (char) sp;
    char c2 = (char) s;
    char c3 = (char) u;
    char c4 = (char) l;
    char c5 = (char) (sp + s);
  }

  void castBoxed(@Signed Integer s, @Unsigned Integer u) {
    char c1 = (char) (int) s;
    char c2 = (char) (int) u;
  }
}
