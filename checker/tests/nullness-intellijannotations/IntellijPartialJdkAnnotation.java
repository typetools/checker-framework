// Tests that an annotations.xml item that annotates only the return type of a method in the
// annotated JDK retains the annotated JDK's annotations on the method's parameters.

import java.util.Objects;

public class IntellijPartialJdkAnnotation {

  // The annotated JDK makes the parameter of Objects.toString(Object) @Nullable.
  int toStringLength() {
    return Objects.toString(null).length();
  }
}
