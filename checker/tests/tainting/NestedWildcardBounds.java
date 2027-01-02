// Test equality of nested wildcards whose bounds differ only in annotations.

import org.checkerframework.checker.tainting.qual.Tainted;
import org.checkerframework.checker.tainting.qual.Untainted;

public class NestedWildcardBounds {

  static class Box<T> {}

  static class UntaintedBox<T extends @Untainted Object> {}

  void superBound(
      Box<Box<? super @Tainted String>> tainted, Box<Box<? super @Untainted String>> untainted) {
    // :: error: [assignment]
    untainted = tainted;
    // :: error: [assignment]
    tainted = untainted;
  }

  void extendsBound(
      Box<Box<? extends @Tainted Box<String>>> tainted,
      Box<Box<? extends @Untainted Box<String>>> untainted) {
    // :: error: [assignment]
    untainted = tainted;
    // :: error: [assignment]
    tainted = untainted;
  }

  // The bound of the type parameter of UntaintedBox makes the wildcards equivalent.
  void extendsBoundOfUntaintedBox(
      Box<UntaintedBox<? extends @Tainted Box<String>>> tainted,
      Box<UntaintedBox<? extends @Untainted Box<String>>> untainted) {
    untainted = tainted;
    tainted = untainted;
  }

  void typeArgumentWithinExtendsBoundOfUntaintedBox(
      Box<UntaintedBox<? extends @Tainted Box<@Tainted String>>> tainted,
      Box<UntaintedBox<? extends @Untainted Box<@Untainted String>>> untainted) {
    // :: error: [assignment]
    untainted = tainted;
    // :: error: [assignment]
    tainted = untainted;
  }
}
