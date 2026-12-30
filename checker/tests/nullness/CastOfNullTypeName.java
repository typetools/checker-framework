// A cast of `null` in an annotation's expression names its type even if a variable has the same
// name as the type.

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
    this.lookup((String) null).toString();
  }

  @RequiresNonNull("this.lookup((java.lang.String) null)")
  void useLookupQualified() {
    this.lookup((String) null).toString();
  }

  void caller() {
    // :: error: (contracts.precondition)
    useLookup();
    // :: error: (contracts.precondition)
    useLookupQualified();
  }
}
