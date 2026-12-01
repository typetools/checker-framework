import org.checkerframework.checker.testchecker.ainfer.qual.AinferSibling1;

// Every enum inherits the member type `EnumDesc` from its implicit superclass `java.lang.Enum`,
// and that inherited member type shadows the type of the same name that is declared in the same
// package.  An enum that is declared in a local class has no name that inference can look up, so
// inference determines its member types from its supertypes, which must therefore include the
// implicit `java.lang.Enum`.  Inference must resolve the name "EnumDesc" to
// `java.lang.Enum.EnumDesc`, which is irrelevant, rather than to the top-level class `EnumDesc`,
// which is relevant.  Inference infers `@AinferSibling1` as the type of each field.  Inference also
// infers `@AinferSibling1` about `charSequenceField` as a postcondition of `assignFields` and as a
// precondition of `useFields`, which `assignFieldsThenUseThem` calls after assigning both fields.
// Inference infers no contract about `enumDescField`, because javac resolves the field's type to
// `java.lang.Enum.EnumDesc`, which is irrelevant.  The goal file shows that inference writes no
// annotation about `enumDescField`, because it discards the field's annotation when it writes the
// file, and that inference writes all three annotations about `charSequenceField`.  Only the
// decision about the annotation on the field depends on how inference resolves the name "EnumDesc";
// the decisions about the contracts use javac's resolution of the name.
//
// Writing `@AinferSibling1` on a `java.lang.Enum.EnumDesc` is itself a relevance violation, which
// this test suppresses because the warning would appear in both passes of the test and the
// annotated copy of this file contains no expected diagnostics.
public class UnnameableEnumInheritsType {

  static void declareLocalClass() {
    class Local {
      enum Nested {
        CONSTANT;

        EnumDesc enumDescField;

        CharSequence charSequenceField;

        void assignFields(
            @SuppressWarnings("anno.on.irrelevant") // intentional:  `EnumDesc` is irrelevant
                @AinferSibling1 EnumDesc e,
            @AinferSibling1 CharSequence c) {
          enumDescField = e;
          charSequenceField = c;
        }

        void assignFieldsThenUseThem(
            @SuppressWarnings("anno.on.irrelevant") // intentional:  `EnumDesc` is irrelevant
                @AinferSibling1 EnumDesc e,
            @AinferSibling1 CharSequence c) {
          enumDescField = e;
          charSequenceField = c;
          useFields();
        }

        void useFields() {}
      }
    }
  }
}
