package org.checkerframework.dataflow.expression;

import com.sun.tools.javac.main.JavaCompiler;
import com.sun.tools.javac.main.Option;
import com.sun.tools.javac.processing.JavacProcessingEnvironment;
import com.sun.tools.javac.util.Context;
import com.sun.tools.javac.util.Options;
import java.util.Collections;
import java.util.List;
import javax.annotation.processing.ProcessingEnvironment;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.util.ElementFilter;
import javax.lang.model.util.Types;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.junit.Assert;
import org.junit.Test;

/**
 * Tests that {@link ArrayCreation#containedOfClass} returns the array creation itself when it is of
 * the requested class, and otherwise searches every subexpression of its dimensions and
 * initializers, not only the dimensions and initializers themselves.
 */
public class ArrayCreationContainedOfClassTest {

  /** The type {@code String}. */
  private final TypeMirror stringType;

  /** The type {@code int}. */
  private final TypeMirror intType;

  /** The type {@code String[]}. */
  private final TypeMirror stringArrayType;

  /** The type {@code int[]}. */
  private final TypeMirror intArrayType;

  /** The type {@code int[][]}. */
  private final TypeMirror intArrayArrayType;

  /** The method {@code String.length()}. */
  private final ExecutableElement lengthMethod;

  /** Creates an ArrayCreationContainedOfClassTest. */
  public ArrayCreationContainedOfClassTest() {
    Context context = new Context();
    Options options = Options.instance(context);
    options.put(Option.SOURCE, "8");
    options.put(Option.TARGET, "8");
    ProcessingEnvironment env = JavacProcessingEnvironment.instance(context);
    JavaCompiler javac = JavaCompiler.instance(context);
    javac.initModules(com.sun.tools.javac.util.List.nil());
    javac.enterDone();

    Types types = env.getTypeUtils();
    TypeElement stringElement = env.getElementUtils().getTypeElement("java.lang.String");
    stringType = stringElement.asType();
    intType = types.getPrimitiveType(TypeKind.INT);
    stringArrayType = types.getArrayType(stringType);
    intArrayType = types.getArrayType(intType);
    intArrayArrayType = types.getArrayType(intArrayType);
    ExecutableElement length = null;
    for (ExecutableElement method : ElementFilter.methodsIn(stringElement.getEnclosedElements())) {
      if (method.getSimpleName().contentEquals("length") && method.getParameters().isEmpty()) {
        length = method;
      }
    }
    if (length == null) {
      throw new Error("No method length() in String");
    }
    lengthMethod = length;
  }

  /**
   * Returns the call {@code this.length()}, whose receiver is a {@code String}.
   *
   * @param thisReference the receiver of the call
   * @return the call {@code this.length()}
   */
  private MethodCall thisLength(ThisReference thisReference) {
    return new MethodCall(intType, lengthMethod, thisReference, Collections.emptyList());
  }

  @Test
  public void arrayCreationItself() {
    // new String[] {}
    ArrayCreation arrayCreation =
        new ArrayCreation(
            stringArrayType, Collections.singletonList(null), Collections.emptyList());
    Assert.assertSame(arrayCreation, arrayCreation.containedOfClass(ArrayCreation.class));
  }

  @Test
  public void subexpressionOfInitializer() {
    // new int[] {this.length()}
    ThisReference thisReference = new ThisReference(stringType);
    ArrayCreation arrayCreation =
        new ArrayCreation(
            intArrayType,
            Collections.singletonList(null),
            Collections.singletonList(thisLength(thisReference)));
    Assert.assertSame(thisReference, arrayCreation.containedOfClass(ThisReference.class));
  }

  @Test
  public void subexpressionOfDimension() {
    // new String[this.length()]
    ThisReference thisReference = new ThisReference(stringType);
    List<@Nullable JavaExpression> dimensions =
        Collections.singletonList(thisLength(thisReference));
    ArrayCreation arrayCreation =
        new ArrayCreation(stringArrayType, dimensions, Collections.emptyList());
    Assert.assertSame(thisReference, arrayCreation.containedOfClass(ThisReference.class));
  }

  @Test
  public void elementOfElementOfFreshArray() {
    // (new int[][] {new int[1]})[0][0]
    ValueLiteral zero = new ValueLiteral(intType, 0);
    ArrayCreation inner =
        new ArrayCreation(
            intArrayType,
            Collections.singletonList(new ValueLiteral(intType, 1)),
            Collections.emptyList());
    ArrayCreation outer =
        new ArrayCreation(
            intArrayArrayType, Collections.singletonList(null), Collections.singletonList(inner));
    ArrayAccess element =
        new ArrayAccess(intType, new ArrayAccess(intArrayType, outer, zero), zero);
    Assert.assertSame(outer, element.containedOfClass(ArrayCreation.class));
  }
}
