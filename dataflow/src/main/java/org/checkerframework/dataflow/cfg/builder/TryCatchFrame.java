package org.checkerframework.dataflow.cfg.builder;

import java.util.List;
import java.util.Set;
import java.util.StringJoiner;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.IntersectionType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.type.TypeVariable;
import javax.lang.model.type.UnionType;
import javax.lang.model.util.Types;

/**
 * A TryCatchFrame contains an ordered list of catch labels that apply to exceptions with specific
 * types.
 */
/*package-private*/ class TryCatchFrame implements TryFrame {

  /**
   * The type caught by a catch block, and the label of that catch block.
   *
   * @param caughtType the type caught by the catch block
   * @param label the label of the catch block
   */
  /*package-private*/ record CatchLabel(TypeMirror caughtType, Label label) {}

  /** The Types utilities. */
  protected final Types types;

  /** An ordered list of catch labels, because catch blocks are ordered. */
  protected final List<CatchLabel> catchLabels;

  /**
   * Constructs a TryCatchFrame.
   *
   * @param types the Types utilities
   * @param catchLabels the catch labels
   */
  public TryCatchFrame(Types types, List<CatchLabel> catchLabels) {
    this.types = types;
    this.catchLabels = catchLabels;
  }

  @Override
  public String toString() {
    if (this.catchLabels.isEmpty()) {
      return "TryCatchFrame: no catch labels.";
    } else {
      StringJoiner sb = new StringJoiner(System.lineSeparator(), "TryCatchFrame: ", "");
      for (CatchLabel catchLabel : this.catchLabels) {
        sb.add(catchLabel.caughtType() + " -> " + catchLabel.label());
      }
      return sb.toString();
    }
  }

  /**
   * Given a type of thrown exception, adds the set of possible control flow successor {@link
   * Label}s to the argument set. Returns true if the exception is known to be caught by one of
   * those labels and false if it might propagate still further.
   */
  @Override
  public boolean possibleLabels(TypeMirror thrown, Set<Label> labels) {
    // A conservative approach would be to say that every catch block might execute for any
    // thrown exception, but we try to do better.
    //
    // We rely on several assumptions that seem to hold as of Java 7.
    // 1) An exception parameter in a catch block must be either a declared type or a union
    // composed of declared types, all of which are subtypes of Throwable.
    // 2) A thrown type must either be a declared type or a variable that extends a declared
    // type, which is a subtype of Throwable.
    //
    // Under those assumptions, if the thrown type (or its bound) is a subtype of the caught
    // type (or one of its alternatives), then the catch block must apply and none of the later
    // ones can apply.
    // Otherwise, if the thrown type (or its bound) is a supertype of the caught type (or one of
    // its alternatives), then the catch block may apply, but so may later ones.
    // Otherwise, the thrown type and the caught type are unrelated declared types, so they do
    // not overlap on any non-null value.
    //
    // If the bound is an intersection type, such as `IOException & Marker`, then the catch block
    // must apply if the intersection is a subtype of the caught type.  The catch block may apply if
    // the caught type is a subtype or supertype of the class bound of the intersection (its first
    // bound), such as `FileNotFoundException` for `IOException & Marker`: a subclass of the caught
    // type might implement the other bounds.

    while (thrown instanceof TypeVariable typeVariable) {
      thrown = typeVariable.getUpperBound();
    }
    assert thrown != null : "thrown type must be bounded by a declared type";
    // The type whose subtypes and supertypes the catch block may apply to.
    TypeMirror overlapThrown;
    if (thrown.getKind() == TypeKind.INTERSECTION) {
      overlapThrown = ((IntersectionType) thrown).getBounds().get(0);
    } else {
      assert thrown instanceof DeclaredType : "thrown type must be bounded by a declared type";
      overlapThrown = thrown;
    }

    for (CatchLabel catchLabel : catchLabels) {
      TypeMirror caught = catchLabel.caughtType();
      boolean canApply = false;

      if (caught.getKind() == TypeKind.DECLARED) {
        DeclaredType declaredCaught = (DeclaredType) caught;
        if (types.isSubtype(thrown, declaredCaught)) {
          // No later catch blocks can apply.
          labels.add(catchLabel.label());
          return true;
        } else if (types.isSubtype(declaredCaught, overlapThrown)
            || types.isSubtype(overlapThrown, declaredCaught)) {
          canApply = true;
        }
      } else {
        assert caught.getKind() == TypeKind.UNION
            : "caught type must be a union or a declared type";
        UnionType caughtUnion = (UnionType) caught;
        for (TypeMirror alternative : caughtUnion.getAlternatives()) {
          assert alternative.getKind() == TypeKind.DECLARED
              : "alternatives of an caught union type must be declared types";
          DeclaredType declaredAlt = (DeclaredType) alternative;
          if (types.isSubtype(thrown, declaredAlt)) {
            // No later catch blocks can apply.
            labels.add(catchLabel.label());
            return true;
          } else if (types.isSubtype(declaredAlt, overlapThrown)
              || types.isSubtype(overlapThrown, declaredAlt)) {
            canApply = true;
          }
        }
      }

      if (canApply) {
        labels.add(catchLabel.label());
      }
    }

    return false;
  }
}
