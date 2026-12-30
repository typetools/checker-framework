package org.checkerframework.checker.nullness;

import com.sun.source.tree.ClassTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.Tree;
import com.sun.source.util.TreePath;
import java.lang.annotation.Annotation;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.TreeSet;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.Element;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.IntersectionType;
import javax.lang.model.type.TypeMirror;
import org.checkerframework.checker.nullness.qual.KeyFor;
import org.checkerframework.checker.nullness.qual.KeyForBottom;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.checker.nullness.qual.PolyKeyFor;
import org.checkerframework.checker.nullness.qual.UnknownKeyFor;
import org.checkerframework.checker.signature.qual.CanonicalName;
import org.checkerframework.common.basetype.BaseTypeChecker;
import org.checkerframework.dataflow.cfg.node.Node;
import org.checkerframework.dataflow.expression.FieldAccess;
import org.checkerframework.dataflow.expression.JavaExpression;
import org.checkerframework.dataflow.expression.JavaExpressionParseException;
import org.checkerframework.dataflow.expression.JavaExpressionScanner;
import org.checkerframework.dataflow.expression.SuperReference;
import org.checkerframework.dataflow.expression.ThisReference;
import org.checkerframework.dataflow.expression.Unknown;
import org.checkerframework.dataflow.util.NodeUtils;
import org.checkerframework.framework.flow.CFAbstractAnalysis;
import org.checkerframework.framework.type.AnnotatedTypeFactory;
import org.checkerframework.framework.type.AnnotatedTypeMirror;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedExecutableType;
import org.checkerframework.framework.type.GenericAnnotatedTypeFactory;
import org.checkerframework.framework.type.QualifierHierarchy;
import org.checkerframework.framework.type.SubtypeIsSupersetQualifierHierarchy;
import org.checkerframework.framework.type.treeannotator.ListTreeAnnotator;
import org.checkerframework.framework.type.treeannotator.TreeAnnotator;
import org.checkerframework.framework.util.StringToJavaExpression;
import org.checkerframework.framework.util.dependenttypes.DependentTypesHelper;
import org.checkerframework.javacutil.AnnotationBuilder;
import org.checkerframework.javacutil.AnnotationUtils;
import org.checkerframework.javacutil.ElementUtils;
import org.checkerframework.javacutil.TreePathUtil;
import org.checkerframework.javacutil.TreeUtils;
import org.checkerframework.javacutil.TypesUtils;

public class KeyForAnnotatedTypeFactory
    extends GenericAnnotatedTypeFactory<KeyForValue, KeyForStore, KeyForTransfer, KeyForAnalysis> {

  /** The @{@link UnknownKeyFor} annotation. */
  protected final AnnotationMirror UNKNOWNKEYFOR =
      AnnotationBuilder.fromClass(elements, UnknownKeyFor.class);

  /** The @{@link KeyForBottom} annotation. */
  protected final AnnotationMirror KEYFORBOTTOM =
      AnnotationBuilder.fromClass(elements, KeyForBottom.class);

  /** The canonical name of the KeyFor class. */
  protected static final @CanonicalName String KEYFOR_NAME = KeyFor.class.getCanonicalName();

  /** The Map.containsKey method. */
  private final ExecutableElement mapContainsKey =
      TreeUtils.getMethod("java.util.Map", "containsKey", 1, processingEnv);

  /** The Map.get method. */
  private final ExecutableElement mapGet =
      TreeUtils.getMethod("java.util.Map", "get", 1, processingEnv);

  /** The Map.put method. */
  private final ExecutableElement mapPut =
      TreeUtils.getMethod("java.util.Map", "put", 2, processingEnv);

  /** The KeyFor.value field/element. */
  protected final ExecutableElement keyForValueElement =
      TreeUtils.getMethod(KeyFor.class, "value", 0, processingEnv);

  /** Moves annotations from one side of a pseudo-assignment to the other. */
  private final KeyForPropagator keyForPropagator = new KeyForPropagator(UNKNOWNKEYFOR);

  /**
   * If true, assume the argument to Map.get is always a key for the receiver map. This is set by
   * the {@code -AassumeKeyFor} command-line argument. However, if the Nullness Checker is being
   * run, then {@code -AassumeKeyFor} disables the Map Key Checker.
   */
  private final boolean assumeKeyFor;

  /**
   * Creates a new KeyForAnnotatedTypeFactory.
   *
   * @param checker the associated checker
   */
  @SuppressWarnings("this-escape")
  public KeyForAnnotatedTypeFactory(BaseTypeChecker checker) {
    super(checker, true);

    assumeKeyFor = checker.hasOption("assumeKeyFor");

    // Add compatibility annotations:
    addAliasedTypeAnnotation(
        "org.checkerframework.checker.nullness.compatqual.KeyForDecl", KeyFor.class, true);
    addAliasedTypeAnnotation(
        "org.checkerframework.checker.nullness.compatqual.KeyForType", KeyFor.class, true);

    // While strictly required for soundness, this leads to too many false positives.  Printing
    // a key or putting it in a map erases all knowledge of what maps it was a key for.
    // TODO: Revisit when side effect annotations are more precise.
    // sideEffectsUnrefineAliases = true;

    this.postInit();
  }

  @Override
  protected Set<Class<? extends Annotation>> createSupportedTypeQualifiers() {
    return new LinkedHashSet<>(
        Arrays.asList(KeyFor.class, UnknownKeyFor.class, KeyForBottom.class, PolyKeyFor.class));
  }

  @Override
  protected ParameterizedExecutableType constructorFromUse(
      NewClassTree tree, boolean inferTypeArgs) {
    ParameterizedExecutableType result = super.constructorFromUse(tree, inferTypeArgs);
    keyForPropagator.propagateNewClassTree(tree, result.executableType().getReturnType(), this);
    return result;
  }

  @Override
  protected TreeAnnotator createTreeAnnotator() {
    return new ListTreeAnnotator(
        super.createTreeAnnotator(), new KeyForPropagationTreeAnnotator(this, keyForPropagator));
  }

  @Override
  protected KeyForAnalysis createFlowAnalysis() {
    // Explicitly call the constructor instead of using reflection.
    return new KeyForAnalysis(checker, this);
  }

  @Override
  public KeyForTransfer createFlowTransferFunction(
      CFAbstractAnalysis<KeyForValue, KeyForStore, KeyForTransfer> analysis) {
    // Explicitly call the constructor instead of using reflection.
    return new KeyForTransfer((KeyForAnalysis) analysis);
  }

  /**
   * Given a set of strings 'values', returns an AnnotationMirror corresponding to @KeyFor(values).
   * The values of the result are sorted.
   *
   * @param values the values for the {@code @KeyFor} annotation
   * @return a {@code @KeyFor} annotation with the given values
   */
  public AnnotationMirror createKeyForAnnotationMirrorWithValue(Set<String> values) {
    AnnotationBuilder builder = new AnnotationBuilder(getProcessingEnv(), KeyFor.class);
    builder.setValue("value", new TreeSet<>(values).toArray());

    // Return the resulting AnnotationMirror
    return builder.build();
  }

  /**
   * Given a string 'value', returns an AnnotationMirror corresponding to @KeyFor(value).
   *
   * @param value the argument to {@code @KeyFor}
   * @return a {@code @KeyFor} annotation with the given value
   */
  public AnnotationMirror createKeyForAnnotationMirrorWithValue(String value) {
    return createKeyForAnnotationMirrorWithValue(Collections.singleton(value));
  }

  /**
   * Returns true if the expression tree is a key for the map.
   *
   * @param mapExpression expression that has type Map
   * @param tree expression that might be a key for the map
   * @return true if the expression is a key for the map
   */
  public boolean isKeyForMap(String mapExpression, ExpressionTree tree) {
    // This test only has an effect if the Map Key Checker is being run on its own.  If the
    // Nullness Checker is being run, then -AassumeKeyFor disables the Map Key Checker.
    if (assumeKeyFor) {
      return true;
    }
    Collection<String> maps = null;
    AnnotatedTypeMirror type = getAnnotatedType(tree);
    AnnotationMirror keyForAnno = type.getAnnotation(KeyFor.class);
    if (keyForAnno != null) {
      maps = AnnotationUtils.getElementValueArray(keyForAnno, keyForValueElement, String.class);
    } else {
      KeyForValue value = getInferredValueFor(tree);
      if (value != null) {
        maps = value.getKeyForMaps();
      }
    }

    return maps != null && maps.contains(mapExpression);
  }

  @Override
  protected QualifierHierarchy createQualifierHierarchy() {
    return new SubtypeIsSupersetQualifierHierarchy(
        getSupportedTypeQualifiers(), processingEnv, KeyForAnnotatedTypeFactory.this);
  }

  /** Returns true if the node is an invocation of Map.containsKey. */
  boolean isMapContainsKey(Tree tree) {
    return TreeUtils.isMethodInvocation(tree, mapContainsKey, getProcessingEnv());
  }

  /** Returns true if the node is an invocation of Map.get. */
  boolean isMapGet(Tree tree) {
    return TreeUtils.isMethodInvocation(tree, mapGet, getProcessingEnv());
  }

  /** Returns true if the node is an invocation of Map.put. */
  boolean isMapPut(Tree tree) {
    return TreeUtils.isMethodInvocation(tree, mapPut, getProcessingEnv());
  }

  /** Returns true if the node is an invocation of Map.containsKey. */
  boolean isMapContainsKey(Node node) {
    return NodeUtils.isMethodInvocation(node, mapContainsKey, getProcessingEnv());
  }

  /** Returns true if the node is an invocation of Map.get. */
  boolean isMapGet(Node node) {
    return NodeUtils.isMethodInvocation(node, mapGet, getProcessingEnv());
  }

  /** Returns true if the node is an invocation of Map.put. */
  boolean isMapPut(Node node) {
    return NodeUtils.isMethodInvocation(node, mapPut, getProcessingEnv());
  }

  /** Returns false. Redundancy in the KeyFor hierarchy is not worth warning about. */
  @Override
  public boolean shouldWarnIfStubRedundantWithBytecode() {
    return false;
  }

  @Override
  protected DependentTypesHelper createDependentTypesHelper() {
    return new KeyForDependentTypesHelper(this);
  }

  /**
   * Converts KeyFor annotations with errors into {@code @UnknownKeyFor} in the type of method
   * invocations. This changes all qualifiers on the type of a method invocation expression, even
   * qualifiers that are not primary annotations. This is unsound for qualifiers on type arguments
   * or array elements on modifiable objects.
   *
   * <p>For example, if the type of some method called, {@code getList(...)}, is changed from {@code
   * List<@KeyFor("a ? b : c") String>} to {@code List<@UnknownKeyFor String>}, then the returned
   * list might have @UnknownKeyFor strings added.
   *
   * <pre>{@code
   * List<String> l = getList(...);
   * l.add(randoString);
   * }</pre>
   *
   * This is probably ok for the KeyFor Checker because most of the collections of keys are
   * unmodifiable.
   */
  static class KeyForDependentTypesHelper extends DependentTypesHelper {

    /**
     * Creates a {@code KeyForDependentTypesHelper}.
     *
     * @param factory annotated type factory
     */
    public KeyForDependentTypesHelper(AnnotatedTypeFactory factory) {
      super(factory);
    }

    @Override
    public void atMethodInvocation(
        AnnotatedExecutableType methodType, MethodInvocationTree methodInvocationTree) {
      if (!hasDependentAnnotations()) {
        return;
      }
      Element methodElt = TreeUtils.elementFromUse(methodInvocationTree);

      // The annotations on `declaredMethodType` will be copied to `methodType`.
      AnnotatedExecutableType declaredMethodType =
          (AnnotatedExecutableType) factory.getAnnotatedType(methodElt);
      if (!hasDependentType(declaredMethodType)) {
        return;
      }

      StringToJavaExpression stringToJavaExpr;
      stringToJavaExpr =
          stringExpr -> {
            JavaExpression result =
                StringToJavaExpression.atMethodInvocation(
                    stringExpr, methodInvocationTree, factory.getChecker());
            Unknown unknown = result.containedOfClass(Unknown.class);
            if (unknown != null) {
              throw JavaExpressionParseException.construct(
                  result.toString(), "Expression " + unknown.toString() + " is unparsable.");
            }
            if (result.containsOfClass(FieldAccess.class)) {
              // Interpret `this` and `super` in the class that contains the call.  It might differ
              // from the class that declares the invoked method.
              TreePath path = factory.getPath(methodInvocationTree);
              ClassTree callerClass = path == null ? null : TreePathUtil.enclosingClass(path);
              if (callerClass != null) {
                FieldAccess hidden =
                    hiddenFieldAccess(result, TreeUtils.elementFromDeclaration(callerClass));
                if (hidden != null) {
                  throw JavaExpressionParseException.construct(
                      result.toString(), hiddenFieldMessage(hidden));
                }
              }
            }
            return result;
          };

      convertAnnotatedTypeMirror(stringToJavaExpr, declaredMethodType);
      this.viewpointAdaptedCopier.visit(declaredMethodType, methodType);
      this.errorAnnoReplacer.visit(methodType.getReturnType());
    }

    /**
     * {@inheritDoc}
     *
     * <p>Rewrites the map expression {@code super} as {@code this}; see {@link #superMapToThis}.
     * Returns an error expression, for which nothing is a key, if the string representation of
     * {@code javaExpr} would name a different field than {@code javaExpr} does; see {@link
     * #hiddenFieldAccess}.
     */
    @Override
    protected JavaExpression transform(JavaExpression javaExpr) {
      FieldAccess hidden = hiddenFieldAccess(javaExpr, null);
      if (hidden != null) {
        return createError(javaExpr.toString(), hiddenFieldMessage(hidden));
      }
      return superMapToThis(javaExpr);
    }

    /**
     * Returns a message stating that the given field access accesses a hidden field.
     *
     * @param hidden a non-null result of {@link #hiddenFieldAccess}
     * @return a message about {@code hidden}
     */
    private static String hiddenFieldMessage(FieldAccess hidden) {
      return String.format(
          "%s does not denote field %s of %s, which another field hides",
          hidden, hidden.getField(), hidden.getField().getEnclosingElement());
    }
  }

  /**
   * Returns a subexpression of {@code expr} that accesses a hidden field, or null if there is none.
   * The string representation of such a field access denotes the hiding field instead.
   *
   * <p>For example, suppose that class {@code Sub} declares a field {@code map} that hides the
   * field {@code map} of its superclass {@code Base}. If a method {@code m} of {@code Sub} has a
   * parameter of type {@code @KeyFor("super.map")}, then at a call {@code other.m(k)}, viewpoint
   * adaptation yields an access of {@code Base}'s field on {@code other}. Its string representation
   * is {@code other.map}, which denotes {@code Sub}'s field. The KeyFor hierarchy compares map
   * expressions as strings, so it would confuse the two maps.
   *
   * @param expr an expression
   * @param currentClass the class in which the string representation of {@code expr} will be
   *     interpreted, which determines what {@code this} and {@code super} mean; if null, use the
   *     types of the {@code this} and {@code super} expressions
   * @return a subexpression of {@code expr} that accesses a hidden field, or null
   */
  private static @Nullable FieldAccess hiddenFieldAccess(
      JavaExpression expr, @Nullable TypeElement currentClass) {
    if (!expr.containsOfClass(FieldAccess.class)) {
      return null;
    }
    @Nullable FieldAccess[] result = {null};
    new JavaExpressionScanner<Void>() {
      @Override
      protected Void visitFieldAccess(FieldAccess fieldAccess, Void unused) {
        // The string representation of a static field access names the class that declares it.
        if (!fieldAccess.isStatic()) {
          JavaExpression receiver = fieldAccess.getReceiver();
          TypeElement receiverClass;
          if (currentClass != null && receiver instanceof ThisReference) {
            receiverClass = currentClass;
          } else if (currentClass != null && receiver instanceof SuperReference) {
            receiverClass = TypesUtils.getTypeElement(currentClass.getSuperclass());
          } else {
            receiverClass = classOfType(receiver.getType());
          }
          if (isHiddenIn(fieldAccess.getField(), receiverClass)) {
            result[0] = fieldAccess;
          }
        }
        return super.visitFieldAccess(fieldAccess, unused);
      }
    }.scan(expr, null);
    return result[0];
  }

  /**
   * Returns the class in which to start looking up a field of an expression of the given type.
   *
   * @param type a type
   * @return the class in which to start looking up a field of an expression of type {@code type},
   *     or null if there is none
   */
  private static @Nullable TypeElement classOfType(TypeMirror type) {
    TypeMirror bound = TypesUtils.upperBound(type);
    while (bound instanceof IntersectionType intersection) {
      // Only the first bound can be a class, and interfaces have no instance fields.
      bound = TypesUtils.upperBound(intersection.getBounds().get(0));
    }
    return TypesUtils.getTypeElement(bound);
  }

  /**
   * Returns true if looking up the name of {@code field} in {@code type} finds a different field.
   *
   * @param field an instance field
   * @param type the class in which to start the lookup, or null
   * @return true if {@code type}, or a superclass of it that precedes the class that declares
   *     {@code field}, declares a field with the same name as {@code field}
   */
  private static boolean isHiddenIn(VariableElement field, @Nullable TypeElement type) {
    Element declaringClass = field.getEnclosingElement();
    String name = field.getSimpleName().toString();
    TypeElement current = type;
    while (current != null && !current.equals(declaringClass)) {
      if (ElementUtils.findFieldInType(current, name) != null) {
        return true;
      }
      current = TypesUtils.getTypeElement(current.getSuperclass());
    }
    return false;
  }

  /**
   * Returns {@code this} if {@code mapExpr} is {@code super}, and otherwise returns {@code
   * mapExpr}.
   *
   * <p>{@code super} and {@code this} denote the same map, but the KeyFor hierarchy compares map
   * expressions as strings. So the two must be written the same way for a key for either one to be
   * a key for the other.
   *
   * <p>A {@code super} within a larger expression is not rewritten. In particular, {@code
   * super.map} is not rewritten as {@code this.map}: the two strings differ if a field of the
   * current class hides {@code map}, and the string {@code this.map} would then name the hiding
   * field. The lookup of a map in {@code NullnessTransfer} also writes such an expression as {@code
   * super.map}.
   *
   * @param mapExpr an expression that denotes a map
   * @return {@code this} if {@code mapExpr} is {@code super}, and otherwise {@code mapExpr}
   */
  public static JavaExpression superMapToThis(JavaExpression mapExpr) {
    if (mapExpr instanceof SuperReference) {
      return new ThisReference(mapExpr.getType());
    }
    return mapExpr;
  }
}
