// The must-call obligation of one array initializer is not discarded because another initializer
// has a type, such as String, that never has an obligation.  The order of the initializers is
// irrelevant.

import org.checkerframework.checker.mustcall.qual.*;

class ArrayInitializerMustCall {

  void resourceFirst(@Owning @MustCall("close") Object r) {
    @MustCall("close") Object o1 = new Object[] {r, "s"}[0];
    // :: error: [assignment]
    @MustCall({}) Object o2 = new Object[] {r, "s"}[0];
  }

  void resourceLast(@Owning @MustCall("close") Object r) {
    @MustCall("close") Object o1 = new Object[] {"s", r}[1];
    // :: error: [assignment]
    @MustCall({}) Object o2 = new Object[] {"s", r}[1];
  }

  void noResource(@Owning @MustCall({}) Object r) {
    @MustCall({}) Object o1 = new Object[] {r, "s"}[0];
    @MustCall({}) Object o2 = new Object[] {"s", r}[1];
  }

  // An explicit obligation on a String is not discarded.
  void stringObligation(@Owning @MustCall({}) Object r, @Owning @MustCall("hashCode") String s) {
    @MustCall("hashCode") Object o1 = new Object[] {r, s}[1];
    // :: error: [assignment]
    @MustCall({}) Object o2 = new Object[] {r, s}[1];
    @MustCall("hashCode") Object o3 = new Object[] {s, r}[0];
    // :: error: [assignment]
    @MustCall({}) Object o4 = new Object[] {s, r}[0];
  }

  void bothObligations(
      @Owning @MustCall("close") Object r, @Owning @MustCall("hashCode") String s) {
    @MustCall({"close", "hashCode"}) Object o1 = new Object[] {r, s}[1];
    // :: error: [assignment]
    @MustCall("close") Object o2 = new Object[] {r, s}[1];
    // :: error: [assignment]
    @MustCall("close") Object o3 = new Object[] {s, r}[0];
  }

  // An explicit qualifier on a String contributes to the component type, in either order.
  void explicitString(@Owning @MustCall({}) Object r, @Owning @MustCall("hashCode") String s) {
    @MustCall("hashCode") Object o1 = new Object[] {r, s}[0];
    // :: error: [assignment]
    @MustCall({}) Object o2 = new Object[] {r, s}[0];
    // :: error: [assignment]
    @MustCall({}) Object o3 = new Object[] {s, r}[1];
  }
}
