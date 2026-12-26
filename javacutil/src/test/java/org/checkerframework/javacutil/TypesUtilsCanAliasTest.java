package org.checkerframework.javacutil;

import com.sun.tools.javac.code.BoundKind;
import com.sun.tools.javac.code.Symtab;
import com.sun.tools.javac.code.Type;
import com.sun.tools.javac.code.Type.ClassType;
import com.sun.tools.javac.code.Type.TypeVar;
import com.sun.tools.javac.code.Type.UnionClassType;
import com.sun.tools.javac.main.JavaCompiler;
import com.sun.tools.javac.processing.JavacProcessingEnvironment;
import com.sun.tools.javac.util.Context;
import com.sun.tools.javac.util.Names;
import javax.annotation.processing.ProcessingEnvironment;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.util.Types;
import org.junit.Assert;
import org.junit.Test;

/** Tests for {@link TypesUtils#canAlias} and {@link TypesUtils#classBoundsAreRelated}. */
public class TypesUtilsCanAliasTest {

  /** Creates a new TypesUtilsCanAliasTest. */
  public TypesUtilsCanAliasTest() {}

  /** The processing environment. All the tests share one, because setting one up is slow. */
  private static final ProcessingEnvironment env;

  /** The javac type utilities, which create intersection types and least upper bounds. */
  private static final com.sun.tools.javac.code.Types javacTypes;

  /** The type utilities. */
  private static final Types types;

  /** The javac name table, which creates the name of a type variable. */
  private static final Names names;

  /** The javac symbol table, which supplies the owner and lower bound of a type variable. */
  private static final Symtab symtab;

  static {
    Context context = new Context();
    env = JavacProcessingEnvironment.instance(context);
    JavaCompiler javac = JavaCompiler.instance(context);
    // The list of modules must be initialized before entering symbols.
    javac.initModules(com.sun.tools.javac.util.List.nil());
    javac.enterDone();
    javacTypes = com.sun.tools.javac.code.Types.instance(context);
    types = env.getTypeUtils();
    names = Names.instance(context);
    symtab = Symtab.instance(context);
  }

  /**
   * Returns the type of the given class or interface, such as {@code java.lang.Integer}.
   *
   * @param canonicalName the canonical name of a class or interface
   * @return the type of the given class or interface
   */
  private static Type type(String canonicalName) {
    return (Type) env.getElementUtils().getTypeElement(canonicalName).asType();
  }

  /**
   * Returns the intersection of the given types.
   *
   * @param first a type, which becomes the first bound of the intersection type
   * @param second another type, which becomes the second bound of the intersection type
   * @return the intersection type {@code first & second}
   */
  private static Type intersection(Type first, Type second) {
    return javacTypes.makeIntersectionType(com.sun.tools.javac.util.List.of(first, second));
  }

  /**
   * Returns the union of the given types, which is the type of a multi-catch exception parameter.
   *
   * @param first an exception type, which becomes the first alternative of the union type
   * @param second another exception type, which becomes the second alternative of the union type
   * @return the union type {@code first | second}
   */
  private static Type union(Type first, Type second) {
    ClassType lub = (ClassType) javacTypes.lub(first, second);
    return new UnionClassType(lub, com.sun.tools.javac.util.List.of(first, second));
  }

  /**
   * Returns the array type whose component type is the given type. Unlike {@link
   * Types#getArrayType}, this method accepts a union type, as the component type of an array type
   * that javac infers from a multi-catch exception parameter.
   *
   * @param componentType a type
   * @return the array type {@code componentType[]}
   */
  private static Type arrayOf(Type componentType) {
    return new Type.ArrayType(componentType, symtab.arrayClass);
  }

  /**
   * Asserts that {@link TypesUtils#canAlias} returns the expected result for the given types, in
   * either order.
   *
   * @param expected the expected result
   * @param a a type
   * @param b another type
   */
  private static void assertCanAlias(boolean expected, TypeMirror a, TypeMirror b) {
    Assert.assertEquals(a + " and " + b, expected, TypesUtils.canAlias(a, b, types));
    Assert.assertEquals(b + " and " + a, expected, TypesUtils.canAlias(b, a, types));
  }

  /**
   * Asserts that {@link TypesUtils#classBoundsAreRelated} returns the expected result for the given
   * types, in either order.
   *
   * @param expected the expected result
   * @param a a type
   * @param b another type
   */
  private static void assertClassBoundsAreRelated(boolean expected, TypeMirror a, TypeMirror b) {
    Assert.assertEquals(a + " and " + b, expected, TypesUtils.classBoundsAreRelated(a, b, types));
    Assert.assertEquals(b + " and " + a, expected, TypesUtils.classBoundsAreRelated(b, a, types));
  }

  /** Declared types can alias exactly when one is a subtype of the other. */
  @Test
  public void declaredTypes() {
    assertCanAlias(true, type("java.lang.Integer"), type("java.lang.Number"));
    assertCanAlias(false, type("java.lang.Integer"), type("java.lang.String"));
  }

  /**
   * A union type can alias a type that is related to one of its alternatives, but not a type that
   * is unrelated to every alternative, even if that type is related to the alternatives' least
   * upper bound.
   */
  @Test
  public void unionType() {
    TypeMirror integerOrLong = union(type("java.lang.Integer"), type("java.lang.Long"));
    assertCanAlias(true, integerOrLong, type("java.lang.Integer"));
    assertCanAlias(true, integerOrLong, type("java.lang.Number"));
    assertCanAlias(true, integerOrLong, type("java.lang.Object"));
    // The erasure of the union type is Number, which is unrelated to Comparable, but Integer and
    // Long are both Comparable.
    assertCanAlias(true, integerOrLong, type("java.lang.Comparable"));
    // The least upper bound of Integer and Long is Number & Comparable<...> & ..., whose erasure
    // is Number, which is a supertype of Double.
    assertCanAlias(false, integerOrLong, type("java.lang.Double"));
  }

  /**
   * The class bounds of a union type are related to those of another type if the class bounds of
   * one of the alternatives are. It does not suffice that the class bounds of the alternatives'
   * least upper bound are.
   */
  @Test
  public void unionTypeClassBounds() {
    TypeMirror integerOrLong = union(type("java.lang.Integer"), type("java.lang.Long"));
    assertClassBoundsAreRelated(true, integerOrLong, type("java.lang.Integer"));
    assertClassBoundsAreRelated(true, integerOrLong, type("java.lang.Number"));
    // `classBoundsAreRelated()` does not consider interface bounds.
    assertClassBoundsAreRelated(true, integerOrLong, type("java.lang.Runnable"));
    // The class bound of the least upper bound of Integer and Long is Number, which is a supertype
    // of Double.
    assertClassBoundsAreRelated(false, integerOrLong, type("java.lang.Double"));
    TypeMirror doubleOrLong = union(type("java.lang.Double"), type("java.lang.Long"));
    assertClassBoundsAreRelated(true, integerOrLong, doubleOrLong);
    TypeMirror doubleOrFloat = union(type("java.lang.Double"), type("java.lang.Float"));
    assertClassBoundsAreRelated(false, integerOrLong, doubleOrFloat);
  }

  /**
   * An array whose component type is a union type can alias an array whose component type is
   * related to the alternatives' least upper bound. Two such arrays can be the same array, even
   * though arrays of the alternatives are unrelated.
   */
  @Test
  public void arrayOfUnionType() {
    TypeMirror integerOrLongArray =
        arrayOf(union(type("java.lang.Integer"), type("java.lang.Long")));
    assertCanAlias(true, integerOrLongArray, integerOrLongArray);
    assertCanAlias(
        true,
        integerOrLongArray,
        arrayOf(union(type("java.lang.Integer"), type("java.lang.Long"))));
    assertCanAlias(true, integerOrLongArray, types.getArrayType(type("java.lang.Integer")));
    assertCanAlias(true, integerOrLongArray, types.getArrayType(type("java.lang.Comparable")));
    assertCanAlias(true, integerOrLongArray, types.getArrayType(type("java.lang.Object")));
    // String[] is a subtype of Comparable[], but no class is a subclass of both Number and String.
    assertCanAlias(false, integerOrLongArray, types.getArrayType(type("java.lang.String")));
  }

  /**
   * Returns a type variable {@code T extends Number & Runnable}. The erasure of {@code T} is {@code
   * Number}, which is unrelated to {@code Runnable}.
   *
   * @return a type variable whose upper bound is {@code Number & Runnable}
   */
  private static TypeVar numberAndRunnableTypeVariable() {
    return typeVariable(intersection(type("java.lang.Number"), type("java.lang.Runnable")));
  }

  /**
   * Returns a type variable {@code T extends Number & Comparable}. {@code Integer} satisfies both
   * bounds.
   *
   * @return a type variable whose upper bound is {@code Number & Comparable}
   */
  private static TypeVar numberAndComparableTypeVariable() {
    return typeVariable(intersection(type("java.lang.Number"), type("java.lang.Comparable")));
  }

  /**
   * Returns a type variable {@code T} with the given upper bound.
   *
   * @param upperBound the upper bound of the type variable
   * @return a type variable whose upper bound is {@code upperBound}
   */
  private static TypeVar typeVariable(Type upperBound) {
    TypeVar result = new TypeVar(names.fromString("T"), symtab.noSymbol, symtab.botType);
    result.setUpperBound(upperBound);
    return result;
  }

  /** A type variable can alias a type that is related to any of its bounds. */
  @Test
  public void typeVariableWithIntersectionBound() {
    TypeMirror typeVariable = numberAndRunnableTypeVariable();
    assertCanAlias(true, typeVariable, type("java.lang.Runnable"));
    assertCanAlias(true, typeVariable, type("java.lang.Number"));
    // Integer is final and is not a Runnable, but a generic array creation can make a T be an
    // Integer.
    assertCanAlias(true, typeVariable, type("java.lang.Integer"));
    assertCanAlias(false, typeVariable, type("java.lang.String"));
    // Thread is a Runnable, but no class is a subclass of both Number and Thread.
    assertCanAlias(false, typeVariable, type("java.lang.Thread"));
  }

  /** A final class can alias a type variable if the final class satisfies every bound. */
  @Test
  public void finalClassSatisfyingEveryBound() {
    TypeMirror typeVariable = numberAndComparableTypeVariable();
    assertCanAlias(true, typeVariable, type("java.lang.Integer"));
    assertCanAlias(
        true, types.getArrayType(typeVariable), types.getArrayType(type("java.lang.Integer")));
    // Boolean is final and is Comparable, but is not a Number.
    assertCanAlias(false, typeVariable, type("java.lang.Boolean"));
  }

  /**
   * A wildcard whose extends bound is a type variable can alias a type that is related to any bound
   * of the type variable.
   */
  @Test
  public void wildcardExtendingTypeVariableWithIntersectionBound() {
    TypeMirror wildcard = types.getWildcardType(numberAndRunnableTypeVariable(), null);
    assertCanAlias(true, wildcard, type("java.lang.Runnable"));
    assertCanAlias(true, wildcard, type("java.lang.Number"));
    // Integer is final and is not a Runnable, but a generic array creation can make a value of the
    // wildcard be an Integer.
    assertCanAlias(true, wildcard, type("java.lang.Integer"));
    assertCanAlias(false, wildcard, type("java.lang.String"));
  }

  /**
   * Returns a wildcard that is a type argument for a type parameter {@code T extends Number &
   * Runnable}, as the {@code ?} in {@code Box<?>} is if {@code Box} is declared as {@code class
   * Box<T extends Number & Runnable>}.
   *
   * @param kind a kind of wildcard
   * @param bound the extends bound or super bound of the wildcard, or {@code Object} if {@code
   *     kind} is {@link BoundKind#UNBOUND}
   * @return a wildcard whose type parameter's upper bound is {@code Number & Runnable}
   */
  private static TypeMirror wildcardForNumberAndRunnableTypeParameter(BoundKind kind, Type bound) {
    return new Type.WildcardType(bound, kind, symtab.boundClass, numberAndRunnableTypeVariable());
  }

  /**
   * A wildcard that has no extends bound can alias a type that is related to any bound of the type
   * parameter that the wildcard is a type argument for.
   */
  @Test
  public void wildcardWithoutExtendsBoundForTypeParameterWithIntersectionBound() {
    TypeMirror unbounded =
        wildcardForNumberAndRunnableTypeParameter(BoundKind.UNBOUND, symtab.objectType);
    TypeMirror superInteger =
        wildcardForNumberAndRunnableTypeParameter(BoundKind.SUPER, type("java.lang.Integer"));
    for (TypeMirror wildcard : new TypeMirror[] {unbounded, superInteger}) {
      assertCanAlias(true, wildcard, type("java.lang.Runnable"));
      assertCanAlias(true, wildcard, type("java.lang.Number"));
      // Integer is final and is not a Runnable, but a generic array creation can make a value of
      // the wildcard be an Integer.
      assertCanAlias(true, wildcard, type("java.lang.Integer"));
      assertCanAlias(false, wildcard, type("java.lang.String"));
    }
  }

  /**
   * A wildcard that has an extends bound can alias a type that is related to the extends bound or
   * to any bound of the type parameter that the wildcard is a type argument for.
   */
  @Test
  public void wildcardWithExtendsBoundForTypeParameterWithIntersectionBound() {
    TypeMirror wildcard =
        wildcardForNumberAndRunnableTypeParameter(
            BoundKind.EXTENDS, type("java.lang.CharSequence"));
    assertCanAlias(true, wildcard, type("java.lang.CharSequence"));
    assertCanAlias(true, wildcard, type("java.lang.Runnable"));
    assertCanAlias(true, wildcard, type("java.lang.Number"));
    // Integer is final and is neither a CharSequence nor a Runnable, but a generic array creation
    // can make a value of the wildcard be an Integer.
    assertCanAlias(true, wildcard, type("java.lang.Integer"));
    // Boolean is not a Number.
    assertCanAlias(false, wildcard, type("java.lang.Boolean"));
  }

  /** A wildcard that has no upper bound can alias any reference type. */
  @Test
  public void unboundedWildcards() {
    TypeMirror unbounded = types.getWildcardType(null, null);
    TypeMirror superInteger = types.getWildcardType(null, type("java.lang.Integer"));
    assertCanAlias(true, unbounded, type("java.lang.String"));
    assertCanAlias(true, superInteger, type("java.lang.String"));
  }

  /** An array of a type variable can alias an array of any of the type variable's bounds. */
  @Test
  public void arrayOfTypeVariableWithIntersectionBound() {
    TypeMirror array = types.getArrayType(numberAndRunnableTypeVariable());
    assertCanAlias(true, array, types.getArrayType(type("java.lang.Runnable")));
    assertCanAlias(true, array, types.getArrayType(type("java.lang.Number")));
    // Integer is final and is not a Runnable, but if U extends Integer & Runnable, a generic array
    // creation of a U[] creates an Integer[], and that array is a T[].
    assertCanAlias(true, array, types.getArrayType(type("java.lang.Integer")));
    assertCanAlias(false, array, types.getArrayType(type("java.lang.String")));
    // Thread[] is a subtype of Runnable[], but no class is a subclass of both Number and Thread.
    assertCanAlias(false, array, types.getArrayType(type("java.lang.Thread")));
    assertCanAlias(true, array, types.getArrayType(type("java.lang.Object")));
  }

  /**
   * An array of a type variable can alias an array of the type variable's erasure, even if the
   * erasure is a final class that does not satisfy every bound, because a generic array creation
   * creates an array of the erasure.
   */
  @Test
  public void arrayOfTypeVariableWithFinalErasure() {
    TypeMirror array =
        types.getArrayType(
            typeVariable(intersection(type("java.lang.Integer"), type("java.lang.Runnable"))));
    assertCanAlias(true, array, types.getArrayType(type("java.lang.Integer")));
    assertCanAlias(false, array, types.getArrayType(type("java.lang.String")));
  }
}
