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
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.Element;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.ArrayType;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.IntersectionType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.util.Elements;
import org.checkerframework.checker.nullness.qual.KeyFor;
import org.checkerframework.checker.nullness.qual.KeyForBottom;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.checker.nullness.qual.PolyKeyFor;
import org.checkerframework.checker.nullness.qual.UnknownKeyFor;
import org.checkerframework.checker.signature.qual.CanonicalName;
import org.checkerframework.common.basetype.BaseTypeChecker;
import org.checkerframework.dataflow.cfg.node.MethodInvocationNode;
import org.checkerframework.dataflow.cfg.node.Node;
import org.checkerframework.dataflow.expression.ArrayAccess;
import org.checkerframework.dataflow.expression.ClassName;
import org.checkerframework.dataflow.expression.FieldAccess;
import org.checkerframework.dataflow.expression.JavaExpression;
import org.checkerframework.dataflow.expression.JavaExpressionConverter;
import org.checkerframework.dataflow.expression.JavaExpressionParseException;
import org.checkerframework.dataflow.expression.JavaExpressionScanner;
import org.checkerframework.dataflow.expression.MethodCall;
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
import org.checkerframework.framework.util.dependenttypes.DependentTypesError;
import org.checkerframework.framework.util.dependenttypes.DependentTypesHelper;
import org.checkerframework.javacutil.AnnotationBuilder;
import org.checkerframework.javacutil.AnnotationUtils;
import org.checkerframework.javacutil.ElementUtils;
import org.checkerframework.javacutil.Resolver;
import org.checkerframework.javacutil.TreePathUtil;
import org.checkerframework.javacutil.TreeUtils;
import org.checkerframework.javacutil.TypesUtils;
import org.plumelib.util.CollectionsP;

/** The annotated type factory for the Map Key Checker. */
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
   *
   * <p>If a map expression is erroneous because its string representation would denote a different
   * map at the call site, then only the primary qualifier becomes {@code @UnknownKeyFor}. Other
   * erroneous qualifiers remain, so a client cannot add a non-key to a returned collection.
   */
  static class KeyForDependentTypesHelper extends DependentTypesHelper {

    /** Determines which method a map expression names. */
    private final Resolver resolver;

    /**
     * Creates a {@code KeyForDependentTypesHelper}.
     *
     * @param factory annotated type factory
     */
    public KeyForDependentTypesHelper(AnnotatedTypeFactory factory) {
      super(factory);
      this.resolver = new Resolver(factory.getProcessingEnv());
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

      // True if the string representation of some map expression would denote a different map.
      boolean[] isMisnamed = {false};
      StringToJavaExpression adaptToCall =
          stringExpr -> {
            JavaExpression result =
                StringToJavaExpression.atMethodInvocation(
                    stringExpr, methodInvocationTree, factory.getChecker());
            Unknown unknown = result.containedOfClass(Unknown.class);
            if (unknown != null) {
              throw JavaExpressionParseException.construct(
                  result.toString(), "Expression " + unknown.toString() + " is unparsable.");
            }
            return result;
          };
      StringToJavaExpression stringToJavaExpr =
          atInvocation(
              adaptToCall, factory.getPath(methodInvocationTree), () -> isMisnamed[0] = true);

      convertAnnotatedTypeMirror(stringToJavaExpr, declaredMethodType);
      this.viewpointAdaptedCopier.visit(declaredMethodType, methodType);
      AnnotatedTypeMirror returnType = methodType.getReturnType();
      if (isMisnamed[0]) {
        // Replace only the primary annotation.  An error expression that remains within the type
        // names no map, so a client cannot add a non-key to a returned collection of keys.
        AnnotationMirror keyForAnno = returnType.getPrimaryAnnotation(KeyFor.class);
        if (keyForAnno != null && containsErrorExpression(keyForAnno)) {
          returnType.replaceAnnotation(((KeyForAnnotatedTypeFactory) factory).UNKNOWNKEYFOR);
        }
      } else {
        this.errorAnnoReplacer.visit(returnType);
      }
    }

    /**
     * Returns true if some map expression of the given annotation is an error expression.
     *
     * @param keyForAnno a {@code @KeyFor} annotation
     * @return true if some map expression of {@code keyForAnno} is an error expression
     */
    private boolean containsErrorExpression(AnnotationMirror keyForAnno) {
      ExecutableElement valueElement = ((KeyForAnnotatedTypeFactory) factory).keyForValueElement;
      return AnnotationUtils.getElementValueArray(keyForAnno, valueElement, String.class).stream()
          .anyMatch(DependentTypesError::isExpressionError);
    }

    /**
     * {@inheritDoc}
     *
     * <p>A map expression that refers to the new object becomes an error expression; see {@link
     * #atConstructorInvocation(NewClassTree)}.
     */
    @Override
    public void atConstructorInvocation(
        AnnotatedExecutableType constructorType, NewClassTree newClassTree) {
      if (!hasDependentAnnotations()) {
        return;
      }
      Element constructorElt = TreeUtils.elementFromUse(newClassTree);

      // The annotations on `declaredType` will be copied to `constructorType`.
      AnnotatedExecutableType declaredType =
          (AnnotatedExecutableType) factory.getAnnotatedType(constructorElt);
      if (!hasDependentType(declaredType)) {
        return;
      }
      convertAnnotatedTypeMirror(atConstructorInvocation(newClassTree), declaredType);
      this.viewpointAdaptedCopier.visit(declaredType, constructorType);
    }

    /**
     * Returns a function that parses a map expression that is written in a contract of a
     * constructor, and viewpoint-adapts it to an invocation of the constructor.
     *
     * <p>The function throws an exception if the map expression refers to the new object, as {@code
     * this} or {@code super}, because no expression at the invocation denotes the new object. If
     * the function returned {@code this} or {@code super}, then {@link #transform} would treat it
     * as the caller's {@code this}. The function also throws an exception if the string
     * representation of its result would denote a different map at the invocation; see {@link
     * #atInvocation}.
     *
     * @param newClassTree a constructor invocation
     * @return a function that viewpoint-adapts a map expression to {@code newClassTree}
     */
    StringToJavaExpression atConstructorInvocation(NewClassTree newClassTree) {
      // For an anonymous class, the contract is written on the super constructor.
      ExecutableElement constructor = TreeUtils.getSuperConstructor(newClassTree);
      StringToJavaExpression adaptToCall =
          stringExpr -> {
            JavaExpression atDeclaration =
                StringToJavaExpression.atMethodDecl(stringExpr, constructor, factory.getChecker());
            // Test the expression before viewpoint-adapting it, because a constructor argument
            // might contain the caller's `this` or `super`.
            if (atDeclaration.containsObjectUnderConstruction(constructor)) {
              throw JavaExpressionParseException.construct(
                  stringExpr, "it refers to the object being constructed");
            }
            return atDeclaration.atConstructorInvocation(newClassTree);
          };
      return atInvocation(adaptToCall, factory.getPath(newClassTree), () -> {});
    }

    /**
     * Returns a function that is like {@code adaptToCall}, but that throws an exception if the
     * string representation of its result would denote a different map at the call site.
     *
     * @param adaptToCall a function that viewpoint-adapts a map expression to a method or
     *     constructor invocation
     * @param callPath the path to the invocation, or null if it is not known
     * @param onMisnamed run before the function throws an exception because a string representation
     *     would denote a different map
     * @return a function that viewpoint-adapts a map expression to the invocation
     */
    StringToJavaExpression atInvocation(
        StringToJavaExpression adaptToCall, @Nullable TreePath callPath, Runnable onMisnamed) {
      // Interpret `this` and `super` in the class that contains the call.  It might differ from the
      // class that declares the invoked method or constructor.
      ClassTree callerTree = callPath == null ? null : TreePathUtil.enclosingClass(callPath);
      TypeElement callerClass =
          callerTree == null ? null : TreeUtils.elementFromDeclaration(callerTree);
      // For a call that corresponds to no AST tree, the leaf is not a method invocation.
      MethodInvocationTree invocation =
          callPath != null && callPath.getLeaf() instanceof MethodInvocationTree invocationTree
              ? invocationTree
              : null;
      return stringExpr -> {
        JavaExpression adapted = adaptToCall.toJavaExpression(stringExpr);
        if (adapted == null) {
          return null;
        }
        if (invocation != null
            && callerClass != null
            && confusesEnclosingInstance(stringExpr, invocation, callerClass)) {
          onMisnamed.run();
          throw JavaExpressionParseException.construct(
              adapted.toString(),
              String.format(
                  "%s in the contract of %s refers to an enclosing instance of %s",
                  stringExpr, TreeUtils.elementFromUse(invocation), callerClass));
        }
        JavaExpression result = hiddenFieldOfThisToSuper(adapted, callerClass);
        String error = misnamedMessage(result, callerClass);
        if (error == null) {
          // `transform` also makes this test, but it does not run `onMisnamed`.
          error = misnamedMessage(result, null);
        }
        if (error != null) {
          onMisnamed.run();
          throw JavaExpressionParseException.construct(result.toString(), error);
        }
        return result;
      };
    }

    /**
     * Returns true if the receiver of {@code invocation} is an enclosing instance, such as {@code
     * Outer.this}, and the string representation of a map expression in the invoked method's
     * contract would instead denote a map of the caller's own {@code this}.
     *
     * <p>For example, suppose that {@code Outer} and its inner class {@code Inner} both extend
     * {@code HashMap}, and that a method {@code require} of {@code Outer} has a parameter of type
     * {@code @KeyFor("super")}. At a call {@code Outer.this.require(k)} in {@code Inner}, the map
     * is {@code Outer.this}. The string representation of a {@link ThisReference} or {@link
     * SuperReference} does not record which class's {@code this} it is, so the map would be written
     * {@code this}, which denotes a different map in {@code Inner}.
     *
     * <p>If {@code callerClass} does not have the member that the map expression names, then the
     * string representation is unambiguous, and this method returns false.
     *
     * @param stringExpr a map expression, as written in the contract of the invoked method
     * @param invocation a method invocation
     * @param callerClass the innermost class that encloses {@code invocation}
     * @return true if the string representation of {@code stringExpr} at {@code invocation} would
     *     denote a map of the caller's own {@code this} rather than of an enclosing instance
     * @throws JavaExpressionParseException if {@code stringExpr} cannot be parsed
     */
    private boolean confusesEnclosingInstance(
        String stringExpr, MethodInvocationTree invocation, TypeElement callerClass)
        throws JavaExpressionParseException {
      ExecutableElement method = TreeUtils.elementFromUse(invocation);
      TypeMirror callerType = callerClass.asType();
      if (ElementUtils.isStatic(method)
          || JavaExpression.isCallersOwnReceiver(invocation, callerType, factory.types)) {
        return false;
      }
      JavaExpression receiver = JavaExpression.getReceiver(invocation);
      if (!(receiver instanceof ThisReference || receiver instanceof SuperReference)) {
        return false;
      }

      // Test the expression before viewpoint-adapting it, because an argument might contain the
      // caller's own `this`.
      JavaExpression atDeclaration =
          StringToJavaExpression.atMethodDecl(stringExpr, method, factory.getChecker());
      boolean[] result = {false};
      new JavaExpressionScanner<Void>() {
        // Sets `result` to true if `callerClass` is a subtype of the class that declares `member`,
        // which is a field or method that is accessed via `this` or `super`.
        private void checkMember(Element member) {
          TypeElement declaringClass = ElementUtils.enclosingTypeElement(member);
          if (declaringClass != null
              && TypesUtils.isErasedSubtype(callerType, declaringClass.asType(), factory.types)) {
            result[0] = true;
          }
        }

        @Override
        protected Void visitFieldAccess(FieldAccess fieldAccess, Void unused) {
          JavaExpression fieldReceiver = fieldAccess.getReceiver();
          if (fieldReceiver instanceof ThisReference || fieldReceiver instanceof SuperReference) {
            checkMember(fieldAccess.getField());
            return null;
          }
          return super.visitFieldAccess(fieldAccess, unused);
        }

        @Override
        protected Void visitMethodCall(MethodCall methodCall, Void unused) {
          JavaExpression callReceiver = methodCall.getReceiver();
          if (callReceiver instanceof ThisReference || callReceiver instanceof SuperReference) {
            checkMember(methodCall.getElement());
            scan(methodCall.getArguments(), unused);
            return null;
          }
          return super.visitMethodCall(methodCall, unused);
        }

        // `this` or `super` is itself the map, or is an argument.  `this` denotes a map in
        // `callerClass` only if `callerClass` has the methods of Map.

        @Override
        protected Void visitThisReference(ThisReference thisRef, Void unused) {
          checkMember(((KeyForAnnotatedTypeFactory) factory).mapGet);
          return null;
        }

        @Override
        protected Void visitSuperReference(SuperReference superRef, Void unused) {
          checkMember(((KeyForAnnotatedTypeFactory) factory).mapGet);
          return null;
        }
      }.scan(atDeclaration, null);
      return result[0];
    }

    /**
     * {@inheritDoc}
     *
     * <p>Rewrites the map expression {@code super} as {@code this}; see {@link #superMapToThis}.
     * Returns an error expression, for which nothing is a key, if the string representation of
     * {@code javaExpr} would name a different field or method than {@code javaExpr} does; see
     * {@link #misnamedMessage}.
     */
    @Override
    protected JavaExpression transform(JavaExpression javaExpr) {
      String error = misnamedMessage(javaExpr, null);
      if (error != null) {
        return createError(javaExpr.toString(), error);
      }
      return superMapToThis(javaExpr);
    }

    /**
     * Rewrites {@code this.f} as {@code super.f} if {@code this.f} accesses a field that a field of
     * {@code currentClass} hides, and {@code super.f} denotes the accessed field.
     *
     * <p>For example, suppose that class {@code Sub} declares a field {@code map} that hides the
     * field {@code map} of its superclass {@code Base}. If a method {@code m} of {@code Base} has a
     * parameter of type {@code @KeyFor("this.map")}, then at a call {@code super.m(k)} in {@code
     * Sub}, viewpoint adaptation yields an access of {@code Base}'s field on {@code this}. Within
     * {@code Sub}, that field is written {@code super.map}.
     *
     * @param expr an expression
     * @param currentClass the class in which the string representation of {@code expr} will be
     *     interpreted, or null if it is not known
     * @return {@code expr}, with accesses of hidden fields of {@code this} written in terms of
     *     {@code super} where possible
     */
    private JavaExpression hiddenFieldOfThisToSuper(
        JavaExpression expr, @Nullable TypeElement currentClass) {
      if (currentClass == null || !expr.containsOfClass(FieldAccess.class)) {
        return expr;
      }
      TypeMirror superclass = currentClass.getSuperclass();
      TypeElement superclassElt = TypesUtils.getTypeElement(superclass);
      if (superclassElt == null) {
        return expr;
      }
      JavaExpressionConverter converter =
          new JavaExpressionConverter() {
            @Override
            protected JavaExpression visitFieldAccess(FieldAccess fieldAccess, Void unused) {
              VariableElement field = fieldAccess.getField();
              if (!fieldAccess.isStatic()
                  && fieldAccess.getReceiver() instanceof ThisReference thisRef
                  && isInnermostThis(thisRef, currentClass)
                  && isHiddenIn(field, currentClass)
                  && !isHiddenIn(field, superclassElt)
                  && TypesUtils.isErasedSubtype(
                      superclass, field.getEnclosingElement().asType(), factory.types)) {
                return new FieldAccess(
                    new SuperReference(superclass), fieldAccess.getType(), field);
              }
              return super.visitFieldAccess(fieldAccess, unused);
            }
          };
      return converter.convert(expr);
    }

    /**
     * Returns true if {@code thisRef} definitely denotes the {@code this} of {@code currentClass},
     * rather than an enclosing instance. The type of {@code thisRef} might be a supertype of the
     * class whose {@code this} it denotes.
     *
     * @param thisRef a use of {@code this} in {@code currentClass}
     * @param currentClass a class
     * @return true if {@code thisRef} definitely denotes the {@code this} of {@code currentClass}
     */
    private boolean isInnermostThis(ThisReference thisRef, TypeElement currentClass) {
      TypeMirror thisType = thisRef.getType();
      if (!TypesUtils.isErasedSubtype(currentClass.asType(), thisType, factory.types)) {
        return false;
      }
      TypeElement inner = currentClass;
      // A static class has no enclosing instance.
      while (!ElementUtils.isStatic(inner)) {
        TypeElement outer = ElementUtils.strictEnclosingTypeElement(inner);
        if (outer == null) {
          return true;
        }
        if (TypesUtils.isErasedSubtype(outer.asType(), thisType, factory.types)) {
          return false;
        }
        inner = outer;
      }
      return true;
    }

    /**
     * Returns an error message if the string representation of {@code expr} denotes a different
     * field or method than {@code expr} does. The KeyFor hierarchy compares map expressions as
     * strings, so it would confuse the two maps.
     *
     * @param expr an expression
     * @param currentClass the class in which the string representation of {@code expr} will be
     *     interpreted; if null, use the types of the {@code this} and {@code super} expressions
     * @return an error message, or null if the string representation denotes what {@code expr} does
     */
    private @Nullable String misnamedMessage(
        JavaExpression expr, @Nullable TypeElement currentClass) {
      if (!expr.containsOfClass(FieldAccess.class) && !expr.containsOfClass(MethodCall.class)) {
        return null;
      }
      MisnamedFinder finder = new MisnamedFinder(currentClass);
      finder.convert(expr);
      return finder.message;
    }

    /**
     * Determines whether the string representation of an expression denotes a different field or
     * method than the expression does; see {@link #misnamedMessage}. After a call to {@link
     * #convert(JavaExpression)}, the field {@link #message} holds the outcome.
     *
     * <p>The result of converting an expression is the expression, but with the type that its
     * string representation has in {@link #currentClass}. That type can differ from the type that
     * the expression stores, which might have been computed in a superclass of {@link
     * #currentClass}. For example, if a class overrides a method {@code Holder holder()} to return
     * a subclass {@code SubHolder}, then {@code this.holder()} has type {@code Holder} in the
     * superclass and type {@code SubHolder} in the class. The type of a subexpression affects which
     * field or method an enclosing expression names.
     */
    private class MisnamedFinder extends JavaExpressionConverter {

      /**
       * The class in which the string representation will be interpreted; if null, use the types of
       * the {@code this} and {@code super} expressions.
       */
      private final @Nullable TypeElement currentClass;

      /**
       * A message about a subexpression whose string representation denotes a different field or
       * method, or null if none has been found.
       */
      @Nullable String message = null;

      /**
       * Creates a MisnamedFinder.
       *
       * @param currentClass the class in which the string representation will be interpreted; if
       *     null, use the types of the {@code this} and {@code super} expressions
       */
      MisnamedFinder(@Nullable TypeElement currentClass) {
        this.currentClass = currentClass;
      }

      @Override
      protected JavaExpression visitThisReference(ThisReference thisRef, Void unused) {
        // `this` might denote an enclosing instance.
        TypeElement enclosing = currentClass;
        while (enclosing != null) {
          TypeMirror enclosingType = enclosing.asType();
          if (TypesUtils.isErasedSubtype(enclosingType, thisRef.getType(), factory.types)) {
            return new ThisReference(enclosingType);
          }
          enclosing = ElementUtils.enclosingTypeElement(enclosing.getEnclosingElement());
        }
        return thisRef;
      }

      @Override
      protected JavaExpression visitSuperReference(SuperReference superRef, Void unused) {
        // `I.super`, for an interface `I`, does not denote a member of the superclass, even if the
        // superclass implements `I`.
        if (currentClass != null && !JavaExpression.isInterfaceType(superRef.getType())) {
          TypeMirror superclass = currentClass.getSuperclass();
          if (superclass.getKind() == TypeKind.DECLARED
              && TypesUtils.isErasedSubtype(superclass, superRef.getType(), factory.types)) {
            return new SuperReference(superclass);
          }
        }
        return superRef;
      }

      @Override
      protected JavaExpression visitArrayAccess(ArrayAccess arrayAccess, Void unused) {
        JavaExpression array = convert(arrayAccess.getArray());
        JavaExpression index = convert(arrayAccess.getIndex());
        TypeMirror type =
            array.getType() instanceof ArrayType arrayType
                ? arrayType.getComponentType()
                : arrayAccess.getType();
        return new ArrayAccess(type, array, index);
      }

      /**
       * {@inheritDoc}
       *
       * <p>Sets {@link #message} if the field is hidden, in which case the string representation of
       * the field access denotes the hiding field instead.
       *
       * <p>For example, suppose that class {@code Sub} declares a field {@code map} that hides the
       * field {@code map} of its superclass {@code Base}. If a method {@code m} of {@code Sub} has
       * a parameter of type {@code @KeyFor("super.map")}, then at a call {@code other.m(k)},
       * viewpoint adaptation yields an access of {@code Base}'s field on {@code other}. Its string
       * representation is {@code other.map}, which denotes {@code Sub}'s field.
       */
      @Override
      protected JavaExpression visitFieldAccess(FieldAccess fieldAccess, Void unused) {
        // The string representation of a static field access names the class that declares it.
        if (fieldAccess.isStatic()) {
          return fieldAccess;
        }
        VariableElement field = fieldAccess.getField();
        JavaExpression receiver = convert(fieldAccess.getReceiver());
        TypeElement receiverClass;
        if (currentClass != null && receiver instanceof ThisReference) {
          receiverClass = currentClass;
        } else if (currentClass != null && receiver instanceof SuperReference) {
          receiverClass = TypesUtils.getTypeElement(currentClass.getSuperclass());
        } else {
          receiverClass = classOfType(receiver.getType());
        }
        if (isHiddenIn(field, receiverClass)) {
          setMessage(
              String.format(
                  "%s does not denote field %s of %s, which another field hides",
                  fieldAccess, field, field.getEnclosingElement()));
          return fieldAccess;
        }

        TypeMirror type = fieldAccess.getType();
        TypeMirror receiverType = TypesUtils.upperBound(receiver.getType());
        if (!factory.types.isSameType(receiver.getType(), fieldAccess.getReceiver().getType())
            && receiverType instanceof DeclaredType declaredType
            && receiverType.getKind() == TypeKind.DECLARED
            && TypesUtils.isErasedSubtype(
                receiverType, field.getEnclosingElement().asType(), factory.types)) {
          type = factory.types.asMemberOf(declaredType, field);
        }
        return new FieldAccess(receiver, type, field);
      }

      /**
       * {@inheritDoc}
       *
       * <p>Sets {@link #message} if the string representation of {@code methodCall} names a
       * different method than {@code methodCall} invokes. It can do so because viewpoint adaptation
       * changes the types of the receiver and the arguments, which affects overload resolution.
       *
       * <p>For example, suppose that class {@code Base} declares {@code pick(Object)} and its
       * subclass {@code Sub} declares {@code pick(String)}. If a method {@code m} of {@code Base}
       * has a parameter of type {@code @KeyFor("this.pick(#1)")}, then at a call {@code
       * super.m("a", k)} in {@code Sub}, viewpoint adaptation yields a call of {@code
       * pick(Object)}. Its string representation is {@code this.pick("a")}, which denotes a call of
       * {@code pick(String)}.
       */
      @Override
      protected JavaExpression visitMethodCall(MethodCall methodCall, Void unused) {
        ExecutableElement method = methodCall.getElement();
        JavaExpression receiver = convert(methodCall.getReceiver());
        List<JavaExpression> arguments = convert(methodCall.getArguments());
        // The result, if the type of the call is the type that `methodCall` stores.
        MethodCall withStoredType =
            new MethodCall(methodCall.getType(), method, receiver, arguments);
        if (receiver instanceof ClassName && !ElementUtils.isStatic(method)) {
          // The receiver is a class literal, such as `String.class`.  Its type is not the type of
          // the ClassName, and viewpoint adaptation does not change it.
          return withStoredType;
        }
        TypeMirror receiverType;
        if (currentClass != null && receiver instanceof ThisReference) {
          receiverType = currentClass.asType();
        } else if (currentClass != null
            && receiver instanceof SuperReference
            && !JavaExpression.isInterfaceType(receiver.getType())) {
          receiverType = currentClass.getSuperclass();
        } else {
          // This case includes `I.super` for an interface `I`, which names a method of `I`.
          receiverType = TypesUtils.upperBound(receiver.getType());
        }

        String name = method.getSimpleName().toString();
        List<TypeMirror> argumentTypes = CollectionsP.mapList(JavaExpression::getType, arguments);
        TreePath path = factory.getChecker().getPathToCompilationUnit();
        TypeElement receiverClass = TypesUtils.getTypeElement(receiverType);
        if (receiverType.getKind() != TypeKind.DECLARED || receiverClass == null) {
          return withStoredType;
        }
        ExecutableElement named = resolver.findMethod(name, receiverType, path, argumentTypes);
        // `this` might denote an enclosing instance.
        while (named == null && receiver instanceof ThisReference) {
          receiverClass = ElementUtils.enclosingTypeElement(receiverClass.getEnclosingElement());
          if (receiverClass == null) {
            return withStoredType;
          }
          receiverType = receiverClass.asType();
          named = resolver.findMethod(name, receiverType, path, argumentTypes);
        }
        if (named == null) {
          return withStoredType;
        }

        if (named.equals(method)) {
          // Prefer the stored type, which might reflect inference of method type arguments.
          if (ElementUtils.isStatic(method)
              || !method.getTypeParameters().isEmpty()
              || factory.types.isSameType(receiver.getType(), methodCall.getReceiver().getType())) {
            return withStoredType;
          }
        } else {
          // A call `super.m()` invokes exactly the method that it names.  Any other call dispatches
          // on the receiver, so it does not matter whether it names an overriding or overridden
          // method.
          Elements elements = factory.getElementUtils();
          if (receiver instanceof SuperReference
              || !(elements.overrides(named, method, receiverClass)
                  || elements.overrides(method, named, receiverClass))) {
            setMessage(
                String.format(
                    "%s denotes a call of %s in %s, not of %s in %s",
                    methodCall,
                    named,
                    named.getEnclosingElement(),
                    method,
                    method.getEnclosingElement()));
            return withStoredType;
          }
        }
        // An overriding method can have a more specific return type.
        TypeMirror type =
            TypesUtils.substituteMethodReturnType(named, receiverType, factory.getProcessingEnv());
        return new MethodCall(type, method, receiver, arguments);
      }

      /**
       * Sets {@link #message}, if it is not already set.
       *
       * @param newMessage the new value for {@link #message}
       */
      private void setMessage(String newMessage) {
        if (message == null) {
          message = newMessage;
        }
      }
    }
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
   * Returns the string that represents, in a {@code @KeyFor} annotation, the map that is the
   * receiver of the given call. Returns null if no string does so unambiguously: the receiver is an
   * enclosing instance, such as {@code Outer.this}, and the class that contains the call is itself
   * a map, so {@code this} denotes a different map.
   *
   * @param call a call of a method of {@code Map}, such as {@code get} or {@code containsKey}
   * @return the string that represents the receiver of {@code call}, or null
   */
  @Nullable String receiverMapName(MethodInvocationNode call) {
    JavaExpression mapExpr =
        superMapToThis(JavaExpression.fromNode(call.getTarget().getReceiver()));
    MethodInvocationTree invocation = call.getTree();
    if (mapExpr instanceof ThisReference && invocation != null) {
      ClassTree callerTree = TreePathUtil.enclosingClass(call.getTreePath());
      TypeElement callerElement =
          callerTree == null ? null : TreeUtils.elementFromDeclaration(callerTree);
      if (callerElement != null) {
        TypeMirror callerType = callerElement.asType();
        TypeMirror mapType = mapGet.getEnclosingElement().asType();
        if (TypesUtils.isErasedSubtype(callerType, mapType, types)
            && !JavaExpression.isCallersOwnReceiver(invocation, callerType, types)) {
          return null;
        }
      }
    }
    return mapExpr.toString();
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
