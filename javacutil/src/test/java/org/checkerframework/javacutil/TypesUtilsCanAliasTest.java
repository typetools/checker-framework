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
import javax.lang.model.type.TypeKind;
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

  /** The javac type utilities. */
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
    Assert.assertEquals(a + " and " + b, expected, TypesUtils.canAlias(a, b, javacTypes));
    Assert.assertEquals(b + " and " + a, expected, TypesUtils.canAlias(b, a, javacTypes));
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
    Assert.assertEquals(
        a + " and " + b, expected, TypesUtils.classBoundsAreRelated(a, b, javacTypes));
    Assert.assertEquals(
        b + " and " + a, expected, TypesUtils.classBoundsAreRelated(b, a, javacTypes));
  }

  /** Class types can alias exactly when one is a subclass of the other. */
  @Test
  public void declaredTypes() {
    assertCanAlias(true, type("java.lang.Integer"), type("java.lang.Number"));
    assertCanAlias(false, type("java.lang.Integer"), type("java.lang.String"));
  }

  /**
   * A primitive type cannot alias any type, even its boxed type or a type that it can be cast to,
   * because a primitive value is not an object.
   */
  @Test
  public void primitiveTypes() {
    TypeMirror intType = types.getPrimitiveType(TypeKind.INT);
    assertCanAlias(false, intType, intType);
    assertCanAlias(false, intType, type("java.lang.Integer"));
    assertCanAlias(false, intType, type("java.lang.Byte"));
    assertCanAlias(false, intType, type("java.lang.Object"));
  }

  /**
   * An array of primitives can alias {@code Object} and the interfaces that every array implements,
   * but not an array of references.
   */
  @Test
  public void arrayOfPrimitives() {
    TypeMirror intArray = types.getArrayType(types.getPrimitiveType(TypeKind.INT));
    assertCanAlias(true, intArray, type("java.lang.Object"));
    assertCanAlias(true, intArray, type("java.io.Serializable"));
    assertCanAlias(true, intArray, intArray);
    assertCanAlias(false, intArray, types.getArrayType(type("java.lang.Object")));
    assertCanAlias(false, intArray, types.getArrayType(types.getPrimitiveType(TypeKind.LONG)));
    // `classBoundsAreRelated()` does not consider interface bounds, but no array is both an array
    // of primitives and an array of an interface type.
    TypeMirror runnableArray = types.getArrayType(type("java.lang.Runnable"));
    assertCanAlias(false, intArray, runnableArray);
    assertClassBoundsAreRelated(false, intArray, runnableArray);
  }

  /**
   * A union type can alias a type that its erasure can be cast to, even if that type is unrelated
   * to every alternative, because a value of a union type need not have the type of any
   * alternative. For example, an element of a {@code (Integer | Long)[]}, which is a {@code
   * Number[]} at run time, can be a {@code Double}.
   */
  @Test
  public void unionType() {
    TypeMirror integerOrLong = union(type("java.lang.Integer"), type("java.lang.Long"));
    assertCanAlias(true, integerOrLong, type("java.lang.Integer"));
    assertCanAlias(true, integerOrLong, type("java.lang.Number"));
    assertCanAlias(true, integerOrLong, type("java.lang.Object"));
    assertCanAlias(true, integerOrLong, type("java.lang.Comparable"));
    assertCanAlias(true, integerOrLong, type("java.lang.Double"));
    // The erasure of the union type is Number, and no class is a subclass of both Number and
    // String.
    assertCanAlias(false, integerOrLong, type("java.lang.String"));
  }

  /**
   * The class bounds of a union type are those of the alternatives' least upper bound, so they can
   * be related to the class bounds of a type that is unrelated to every alternative.
   */
  @Test
  public void unionTypeClassBounds() {
    TypeMirror integerOrLong = union(type("java.lang.Integer"), type("java.lang.Long"));
    assertClassBoundsAreRelated(true, integerOrLong, type("java.lang.Integer"));
    assertClassBoundsAreRelated(true, integerOrLong, type("java.lang.Number"));
    // `classBoundsAreRelated()` does not consider interface bounds.
    assertClassBoundsAreRelated(true, integerOrLong, type("java.lang.Runnable"));
    // The class bound of the least upper bound of Integer and Long is Number, which is a supertype
    // of Double.  A `(Integer | Long)[]` whose run-time class is `Number[]` can contain a Double.
    assertClassBoundsAreRelated(true, integerOrLong, type("java.lang.Double"));
    TypeMirror doubleOrFloat = union(type("java.lang.Double"), type("java.lang.Float"));
    assertClassBoundsAreRelated(true, integerOrLong, doubleOrFloat);
    // No String is a Number.
    assertClassBoundsAreRelated(false, integerOrLong, type("java.lang.String"));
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
   * Number}.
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

  /**
   * A type variable can alias a type that can alias its erasure, even a final class that does not
   * satisfy every bound of the type variable, but not one that is incompatible with its erasure.
   */
  @Test
  public void typeVariableWithIntersectionBound() {
    TypeMirror typeVariable = numberAndRunnableTypeVariable();
    assertCanAlias(true, typeVariable, type("java.lang.Runnable"));
    assertCanAlias(true, typeVariable, type("java.lang.Number"));
    // Integer is final and is not a Runnable, but if `U extends Integer & Runnable`, a generic
    // array creation of a U[] creates an Integer[], which can be passed as a T[], and an Integer
    // stored into that array is a T.
    assertCanAlias(true, typeVariable, type("java.lang.Integer"));
    assertCanAlias(false, typeVariable, type("java.lang.String"));
    // Thread is a Runnable, but no class is a subclass of both Number and Thread.
    assertCanAlias(false, typeVariable, type("java.lang.Thread"));
  }

  /**
   * An intersection type is compared by its erasure, because javac can infer {@code (Number &
   * Runnable)[]} as the type of a generic array creation that creates a {@code Number[]}, which can
   * contain an {@code Integer}.
   */
  @Test
  public void intersectionType() {
    TypeMirror intersection = intersection(type("java.lang.Number"), type("java.lang.Runnable"));
    assertCanAlias(true, intersection, type("java.lang.Runnable"));
    assertCanAlias(true, intersection, type("java.lang.Integer"));
    assertClassBoundsAreRelated(true, intersection, type("java.lang.Integer"));
    assertCanAlias(false, intersection, type("java.lang.String"));
    // Thread is a Runnable, but no class is a subclass of both Number and Thread.
    assertCanAlias(false, intersection, type("java.lang.Thread"));
    assertClassBoundsAreRelated(false, intersection, type("java.lang.Thread"));
  }

  /**
   * Two type variables whose class bounds are related can alias, even if their secondary interface
   * bounds cannot be cast to each other, because a generic array creation can make a value of a
   * type variable be an object that does not have its secondary bounds. Two interface types that
   * cannot be cast to each other cannot alias.
   */
  @Test
  public void disjointSecondaryInterfaceBounds() {
    Type i = type("java.lang.constant.ClassDesc");
    Type j = type("java.lang.constant.MethodTypeDesc");
    // The test is meaningful only if the two interfaces cannot be cast to each other.
    Assert.assertFalse(javacTypes.isCastable(i, j));
    assertCanAlias(false, i, j);
    TypeMirror x = typeVariable(intersection(type("java.lang.Number"), i));
    TypeMirror y = typeVariable(intersection(type("java.lang.Integer"), j));
    assertCanAlias(true, x, y);
    // The class bounds are unrelated.
    assertCanAlias(false, x, typeVariable(intersection(type("java.lang.String"), j)));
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
    // Integer is final and is not a Runnable, but a value of the type variable can be an Integer.
    assertCanAlias(true, wildcard, type("java.lang.Integer"));
    assertCanAlias(false, wildcard, type("java.lang.String"));
  }

  /**
   * Returns a wildcard whose {@code bound} field is a type parameter {@code T extends Number &
   * Runnable}. javac might have set that field when substituting the wildcard for a type parameter
   * of a declaration other than the one that the wildcard is a type argument for.
   *
   * @param kind a kind of wildcard
   * @param bound the extends bound or super bound of the wildcard, or {@code Object} if {@code
   *     kind} is {@link BoundKind#UNBOUND}
   * @return a wildcard whose {@code bound} field has upper bound {@code Number & Runnable}
   */
  private static TypeMirror wildcardWithNumberAndRunnableBoundField(BoundKind kind, Type bound) {
    return new Type.WildcardType(bound, kind, symtab.boundClass, numberAndRunnableTypeVariable());
  }

  /**
   * A wildcard that has no extends bound can alias any reference type, whatever its {@code bound}
   * field says, because that field might name a type parameter of an unrelated declaration.
   */
  @Test
  public void wildcardWithoutExtendsBoundIgnoresBoundField() {
    TypeMirror unbounded =
        wildcardWithNumberAndRunnableBoundField(BoundKind.UNBOUND, symtab.objectType);
    TypeMirror superInteger =
        wildcardWithNumberAndRunnableBoundField(BoundKind.SUPER, type("java.lang.Integer"));
    for (TypeMirror wildcard : new TypeMirror[] {unbounded, superInteger}) {
      assertCanAlias(true, wildcard, type("java.lang.Runnable"));
      assertCanAlias(true, wildcard, type("java.lang.Integer"));
      assertCanAlias(true, wildcard, type("java.lang.String"));
    }
  }

  /**
   * A wildcard that has an extends bound can alias a type that can alias its extends bound,
   * whatever its {@code bound} field says.
   */
  @Test
  public void wildcardWithExtendsBoundIgnoresBoundField() {
    TypeMirror wildcard =
        wildcardWithNumberAndRunnableBoundField(BoundKind.EXTENDS, type("java.lang.CharSequence"));
    assertCanAlias(true, wildcard, type("java.lang.CharSequence"));
    assertCanAlias(true, wildcard, type("java.lang.Runnable"));
    // String implements CharSequence, though it is not a Number.
    assertCanAlias(true, wildcard, type("java.lang.String"));
    // Integer is final and does not implement CharSequence.
    assertCanAlias(false, wildcard, type("java.lang.Integer"));
  }

  /** A wildcard that has no upper bound can alias any reference type. */
  @Test
  public void unboundedWildcards() {
    TypeMirror unbounded = types.getWildcardType(null, null);
    TypeMirror superInteger = types.getWildcardType(null, type("java.lang.Integer"));
    assertCanAlias(true, unbounded, type("java.lang.String"));
    assertCanAlias(true, superInteger, type("java.lang.String"));
  }

  /**
   * An array of a type variable can alias an array of any of the type variable's bounds, and an
   * array of a class that is related to the type variable's class bound.
   */
  @Test
  public void arrayOfTypeVariableWithIntersectionBound() {
    TypeMirror array = types.getArrayType(numberAndRunnableTypeVariable());
    assertCanAlias(true, array, types.getArrayType(type("java.lang.Runnable")));
    assertCanAlias(true, array, types.getArrayType(type("java.lang.Number")));
    // Integer is final and is not a Runnable, but if `U extends Integer & Runnable`, a generic
    // array creation of a U[] creates an Integer[], which can be passed as a T[].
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

  /**
   * An array of an interface can alias an array of any reference type, even a final class that does
   * not implement the interface, because {@code canAlias} conservatively treats an interface
   * component type as {@code Object}. Arrays of unrelated classes, and arrays of primitive and
   * reference types, cannot alias.
   */
  @Test
  public void arrayOfInterface() {
    TypeMirror runnableArray = types.getArrayType(type("java.lang.Runnable"));
    TypeMirror integerArray = types.getArrayType(type("java.lang.Integer"));
    TypeMirror stringArray = types.getArrayType(type("java.lang.String"));
    assertCanAlias(true, runnableArray, integerArray);
    assertCanAlias(true, runnableArray, stringArray);
    assertCanAlias(true, types.getArrayType(runnableArray), types.getArrayType(integerArray));
    assertCanAlias(false, types.getArrayType(integerArray), types.getArrayType(stringArray));
    assertCanAlias(false, runnableArray, types.getArrayType(types.getPrimitiveType(TypeKind.INT)));
    assertCanAlias(false, runnableArray, type("java.lang.Runnable"));
  }

  /**
   * An array of a type variable whose bound is an array of an interface can be the same array as an
   * array of a type variable whose bound is an array of an unrelated interface, because one object
   * can implement both interfaces.
   */
  @Test
  public void arrayOfTypeVariableWithInterfaceArrayBound() {
    TypeMirror runnables = arrayOfTypeVariableWithArrayBound("java.lang.Runnable");
    TypeMirror comparables = arrayOfTypeVariableWithArrayBound("java.lang.Comparable");
    Assert.assertTrue(TypesUtils.classBoundsAreRelated(runnables, comparables, javacTypes));
    Assert.assertTrue(TypesUtils.classBoundsAreRelated(comparables, runnables, javacTypes));
    assertCanAlias(true, runnables, comparables);
    // Arrays of arrays of unrelated classes cannot be the same array.
    TypeMirror integers = arrayOfTypeVariableWithArrayBound("java.lang.Integer");
    TypeMirror strings = arrayOfTypeVariableWithArrayBound("java.lang.String");
    Assert.assertFalse(TypesUtils.classBoundsAreRelated(integers, strings, javacTypes));
    assertCanAlias(false, integers, strings);
  }

  /**
   * A type variable whose bound is an array type is compared like the array type. Only a captured
   * type variable can have such a bound.
   */
  @Test
  public void typeVariableWithArrayBound() {
    TypeMirror runnables = typeVariable(arrayOf(type("java.lang.Runnable")));
    TypeMirror comparables = typeVariable(arrayOf(type("java.lang.Comparable")));
    TypeMirror integers = typeVariable(arrayOf(type("java.lang.Integer")));
    TypeMirror strings = typeVariable(arrayOf(type("java.lang.String")));
    // A `D[]` has both types, if `D` implements both interfaces.
    assertClassBoundsAreRelated(true, runnables, comparables);
    assertCanAlias(true, runnables, comparables);
    assertClassBoundsAreRelated(true, runnables, arrayOf(type("java.lang.Integer")));
    assertCanAlias(true, runnables, arrayOf(type("java.lang.Integer")));
    assertCanAlias(true, runnables, integers);
    assertClassBoundsAreRelated(false, integers, strings);
    assertCanAlias(false, integers, strings);
  }

  /**
   * Returns the type {@code T[]}, where {@code T extends C[]} for the given class or interface
   * {@code C}.
   *
   * @param canonicalName the canonical name of a class or interface
   * @return an array type whose component type is a type variable whose bound is an array type
   */
  private static TypeMirror arrayOfTypeVariableWithArrayBound(String canonicalName) {
    return types.getArrayType(typeVariable(arrayOf(type(canonicalName))));
  }
}
