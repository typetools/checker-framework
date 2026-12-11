// Tests that the Value Checker does not apply the placeholder BottomVal for an annotations.xml
// @MinLen annotation.

import java.lang.reflect.Method;
import org.checkerframework.common.value.qual.ArrayLen;
import org.checkerframework.common.value.qual.MinLen;

public class IntellijMinLen {

  void getBytes(String s) {
    byte @MinLen(3) [] atLeastThree = s.getBytes();
    // :: error: [assignment]
    byte @MinLen(4) [] atLeastFour = s.getBytes();
    // :: error: [assignment]
    byte @ArrayLen(1) [] bytes = s.getBytes();
  }

  void getMethods(Class<?> c) {
    // :: error: [assignment]
    Method @ArrayLen(1) [] methods = c.getMethods();
  }
}
