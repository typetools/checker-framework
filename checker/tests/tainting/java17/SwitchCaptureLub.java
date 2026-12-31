// @below-java17-jdk-skip-test
// Test case for https://github.com/typetools/checker-framework/issues/6872

import java.util.Comparator;
import java.util.List;

public class SwitchCaptureLub {
  <T> void switchArms(
      int i,
      Comparator<List<T>> c1,
      Comparator<Object> c2,
      List<? super Comparator<? super List<T>>> sink) {
    sink.add(
        switch (i) {
          // :: error: [argument]
          case 2 -> c1;
          // :: error: [argument]
          default -> c2;
        });
  }
}
