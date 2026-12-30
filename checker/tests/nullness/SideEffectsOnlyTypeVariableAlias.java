import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

// A call that side-effects a field of one receiver might change the same field of another receiver
// whose type is unrelated by subtyping, if some class might be a subtype of both types.
public class SideEffectsOnlyTypeVariableAlias {

  // `f` is a String, which cannot be a Holder.  If it were an Object, then a call that
  // side-effects `b.f` might modify the object that it holds, which might be `a`.
  static class Holder {
    @Nullable String f;
  }

  interface Left {}

  interface Right {}

  static class Sub1 extends Holder {}

  static class Sub2 extends Holder {}

  @SideEffectsOnly("#1.f")
  static void clearF(Holder h) {
    h.f = null;
  }

  // A class might extend Holder and implement both Left and Right, so `left` might be `right`.
  <L extends Holder & Left, R extends Holder & Right> void typeVariables(L left, R right) {
    left.f = "";
    clearF(right);
    // :: error: (dereference.of.nullable)
    left.f.toString();
  }

  // No object is both a Sub1 and a Sub2, so `a` is not `b`.
  void unrelatedClasses(Sub1 a, Sub2 b) {
    a.f = "";
    clearF(b);
    a.f.toString();
  }
}
