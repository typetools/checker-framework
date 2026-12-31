import org.checkerframework.checker.index.qual.LTLengthOf;
import org.checkerframework.checker.index.qual.NonNegative;
import org.checkerframework.dataflow.qual.Pure;

// Assigning a field does not affect the length of an array or a string that is the value of a local
// variable, whether the local variable is a formal parameter or is declared in a method body.
public class ReassignmentDeclaredInBody {

  int length;
  int f;

  void arrayFormalParameter(int[] a, int[] b, @NonNegative int i) {
    if (i + a.length < b.length) {
      this.length = 5;
      @LTLengthOf(value = "b", offset = "a.length") int k = i;
    }
  }

  void arrayDeclaredInBody(int[] param, int[] b, @NonNegative int i) {
    int[] a = param;
    if (i + a.length < b.length) {
      this.length = 5;
      @LTLengthOf(value = "b", offset = "a.length") int k = i;
    }
  }

  void stringFormalParameter(String s, int[] b, @NonNegative int i) {
    if (i + s.length() < b.length) {
      this.f = 5;
      @LTLengthOf(value = "b", offset = "s.length()")
      int k = i;
    }
  }

  void stringDeclaredInBody(String param, int[] b, @NonNegative int i) {
    String s = param;
    if (i + s.length() < b.length) {
      this.f = 5;
      @LTLengthOf(value = "b", offset = "s.length()")
      int k = i;
    }
  }

  // Assigning the local variable itself does discard a refined type that names it.
  void arrayDeclaredInBodyReassigned(int[] param, int[] b, @NonNegative int i, int[] c) {
    int[] a = param;
    if (i + a.length < b.length) {
      a = c;
      // :: error: [assignment]
      @LTLengthOf(value = "b", offset = "a.length") int k = i;
    }
  }

  // Two local variables have the same name, so the checker discards a refined type that names one
  // of
  // them, even though that refined type names the one that is in scope.
  void twoVariablesWithSameName(int[] param, int[] b, @NonNegative int i) {
    if (i == 22) {
      String a = "hello";
    }
    int[] a = param;
    if (i + a.length < b.length) {
      this.length = 5;
      // :: error: [assignment]
      @LTLengthOf(value = "b", offset = "a.length") int k = i;
    }
  }

  // In each method below, a refined type names a static member of a class, and an inner block
  // declares a local variable with the same name as the class.  Within the block, the refined type
  // seems to name the local variable, but the assignment does affect the refined type.

  void sameNameAsClassInUnnamedPackage(int[] b, @NonNegative int i, classWithLengthField other) {
    if (i + classWithLengthField.length < b.length) {
      {
        int[] classWithLengthField;
        other.length = 1000;
      }
      // :: error: [array.access.unsafe.high]
      b[i + classWithLengthField.length] = 0;
    }
  }

  void sameNameAsClassWithLengthMethod(int[] b, @NonNegative int i, classWithLengthMethod other) {
    if (i + classWithLengthMethod.length() < b.length) {
      {
        String classWithLengthMethod;
        other.f = 1000;
      }
      // :: error: [array.access.unsafe.high]
      b[i + classWithLengthMethod.length()] = 0;
    }
  }

  void sameNameAsLocalClass(int[] b, @NonNegative int i) {
    class localClass extends classWithLengthField {}
    localClass other = new localClass();
    if (i + localClass.length < b.length) {
      {
        int[] localClass;
        other.length = 1000;
      }
      // :: error: [array.access.unsafe.high]
      b[i + localClass.length] = 0;
    }
  }
}

class classWithLengthField {
  static @NonNegative int length;
}

class classWithLengthMethod {
  static @NonNegative int f;

  @Pure
  static @NonNegative int length() {
    return f;
  }
}
