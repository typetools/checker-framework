// Test that the Constant Value Checker does not crash on a call to `length()` whose receiver's type
// is
// a type variable, and that the checker uses the type variable's upper bound.

import org.checkerframework.common.value.qual.ArrayLen;
import org.checkerframework.common.value.qual.ArrayLenRange;
import org.checkerframework.common.value.qual.IntRange;
import org.checkerframework.common.value.qual.IntVal;
import org.checkerframework.common.value.qual.StringVal;

public class LengthOfTypeVariable {

  <T extends String> void unannotatedBound(T t) {
    @IntRange(from = 0) int x = t.length();
    // :: error: (assignment)
    @IntVal(3) int y = t.length();
  }

  <T extends @ArrayLen(3) String> void arrayLenBound(T t) {
    @IntVal(3) int x = t.length();
    // :: error: (assignment)
    @IntVal(4) int y = t.length();
  }

  <T extends @ArrayLenRange(from = 2, to = 5) String> void arrayLenRangeBound(T t) {
    @IntRange(from = 2, to = 5) int x = t.length();
  }

  <T extends @StringVal("abc") String> void stringValBound(T t) {
    @IntVal(3) int x = t.length();
  }

  <T extends String, U extends T> void nestedBound(U u) {
    @IntRange(from = 0) int x = u.length();
  }
}
