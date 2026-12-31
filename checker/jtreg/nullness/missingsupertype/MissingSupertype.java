/*
 * @test
 * @summary A method that might modify an object from which a class with a missing supertype is
 *   reachable might modify any object, because the inherited fields are not known.
 *
 * @compile libsrc/Missing.java libsrc/Child.java libsrc/Holder.java
 * @build DeleteMissingClassFile
 * @run main DeleteMissingClassFile
 * @compile/fail/ref=MissingSupertype.goal -XDrawDiagnostics -processor org.checkerframework.checker.nullness.NullnessChecker MissingSupertype.java
 */

import lib.Holder;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

public class MissingSupertype {

  static final class Other {
    @Nullable String field;
  }

  @SideEffectsOnly("#1")
  String modify(Holder holder) {
    return "";
  }

  // `lib.Missing` might declare a field that refers to `other`, so `modify(holder)` might assign
  // `other.field` after the first dereference evaluates it.  Therefore, the first dereference does
  // not show that `other.field` is non-null at the second dereference.
  void test(Other other, Holder holder) {
    other.field.concat(modify(holder));
    other.field.toString();
  }
}
