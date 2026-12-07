// warning: Ignoring annotation @org.checkerframework.common.value.qual.MinLen on item
// 'java.lang.String byte[] getBytes()' in annotations.xml: annotation element values are not
// supported

// Tests that the Value Checker does not apply the placeholder BottomVal for an annotations.xml
// @MinLen annotation.

import java.lang.reflect.Method;
import org.checkerframework.common.value.qual.ArrayLen;

public class IntellijMinLen {

  void getBytes(String s) {
    // :: error: [assignment]
    byte @ArrayLen(1) [] bytes = s.getBytes();
  }

  void getMethods(Class<?> c) {
    // :: error: [assignment]
    Method @ArrayLen(1) [] methods = c.getMethods();
  }
}
