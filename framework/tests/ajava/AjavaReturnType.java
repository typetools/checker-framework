package ajavatest;

// The ajava file for this class writes `@Odd` on the type of field `anonOddField` and on the return
// types of methods `toOdd` and `anonToOdd`, but not on their formal parameters.  The assignment
// and each `return` statement are errors only if the type of the declaration, as seen when
// checking the method body, includes the annotation from the ajava file.

public class AjavaReturnType {
  String toOdd(String s) {
    // :: error: (return)
    return s;
  }

  Object anon() {
    return new Object() {
      String anonOddField;

      void setAnonOddField(String s) {
        // :: error: (assignment)
        anonOddField = s;
      }

      String anonToOdd(String s) {
        // :: error: (return)
        return s;
      }
    };
  }
}
