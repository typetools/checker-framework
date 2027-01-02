// A cast of `null` in an annotation's expression names its type even if a variable has the same
// name as the type.
//
// The store does not retain a refinement of a method call that has a cast of `null` as an argument,
// so a precondition about such a call has no effect within the method; see
// CastNullArgumentRefinement.java.

import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.checker.nullness.qual.RequiresNonNull;
import org.checkerframework.dataflow.qual.Pure;

public class CastOfNullTypeName {

  // A field whose name is that of a class does not obscure the class in a cast.
  @Nullable Object String;

  @Nullable Object value;

  @Pure
  @Nullable Object lookup(@Nullable String key) {
    return value;
  }

  @RequiresNonNull("this.lookup((String) null)")
  void useLookup() {
    // :: error: (dereference.of.nullable)
    this.lookup((String) null).toString();
  }

  @RequiresNonNull("this.lookup((java.lang.String) null)")
  void useLookupQualified() {
    // :: error: (dereference.of.nullable)
    this.lookup((String) null).toString();
  }

  static class Outer<T> {
    class Inner<U> {}
  }

  @Pure
  @Nullable Object lookupInner(Outer<String>.@Nullable Inner<Integer> key) {
    return value;
  }

  // The type of the cast is an inner class of a parameterized type.
  @RequiresNonNull("this.lookupInner((Outer<String>.Inner<Integer>) null)")
  void useLookupInner() {
    // :: error: (dereference.of.nullable)
    this.lookupInner((Outer<String>.Inner<Integer>) null).toString();
  }

  void caller() {
    // :: error: (contracts.precondition)
    useLookup();
    // :: error: (contracts.precondition)
    useLookupQualified();
    // :: error: (contracts.precondition)
    useLookupInner();
  }
}
