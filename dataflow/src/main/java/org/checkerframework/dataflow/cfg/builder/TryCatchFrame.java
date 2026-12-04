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
import org.checkerframework.checker.modifiability.qual.Growable;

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
  public boolean possibleLabels(TypeMirror thrown, @Growable Set<Label> labels) {
    // A conservative approach would be to say that every catch block might execute for any
    // thrown exception, but we try to do better.
    //
    // We rely on several assumptions that seem to hold as of Java 7.
    // 1) An exception parameter in a catch block must be either a declared type or a union
    // composed of declared types, all of which are subtypes of Throwable.
    // 2) A thrown type must be a declared type, a type variable, an intersection type, or a union
    // type (when a multi-catch exception parameter is rethrown), and it is a subtype of Throwable.
    // A union type is handled by handling each of its alternatives.  Repeatedly replacing a type
    // variable by its upper bound and an intersection type by its first bound yields a class, the
    // "class bound" of the thrown type.
    // For example, the class bound of `IOException & Marker` is `IOException`, and the class bound
    // of `F & Marker`, where `F extends Exception`, is `Exception`.
    //
    // Under those assumptions, if the thrown type is a subtype of the caught type (or one of its
    // alternatives), then the catch block must apply and none of the later ones can apply.
    // Otherwise, if the caught type (or one of its alternatives) is a subtype of the class bound
    // of the thrown type, then the catch block might apply, but so might later ones.  For example,
    // if the thrown type is `IOException & Marker`, then a `FileNotFoundException` catch block
    // might apply, because a subclass of `FileNotFoundException` might implement `Marker`.
    // Otherwise, the caught type and the class bound of the thrown type are unrelated classes, so
    // they do not overlap on any non-null value.

    if (thrown.getKind() == TypeKind.UNION) {
      // Every value of the union is a value of one of its alternatives.
      boolean allAlternativesCaught = true;
      for (TypeMirror alternative : ((UnionType) thrown).getAlternatives()) {
        // Use `&=`, not `&&`, so that every alternative's labels are added.
        allAlternativesCaught &= possibleLabels(alternative, labels);
      }
      return allAlternativesCaught;
    }

    TypeMirror thrownClassBound = thrown;
    while (thrownClassBound.getKind() != TypeKind.DECLARED) {
      if (thrownClassBound.getKind() == TypeKind.INTERSECTION) {
        // Sound, because every value of the intersection is a value of its first bound.  Only the
        // first bound can be a class or type variable; the others are interfaces.
        thrownClassBound = ((IntersectionType) thrownClassBound).getBounds().get(0);
      } else {
        assert thrownClassBound.getKind() == TypeKind.TYPEVAR
            : "thrown type must be a declared type, a type variable, or an intersection type: "
                + thrown;
        thrownClassBound = ((TypeVariable) thrownClassBound).getUpperBound();
      }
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
        } else if (types.isSubtype(declaredCaught, thrownClassBound)) {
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
          } else if (types.isSubtype(declaredAlt, thrownClassBound)) {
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
