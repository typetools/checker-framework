package org.checkerframework.framework.util.dependenttypes;

import com.sun.source.tree.AnnotationTree;
import com.sun.source.tree.ArrayAccessTree;
import com.sun.source.tree.AssignmentTree;
import com.sun.source.tree.BinaryTree;
import com.sun.source.tree.BlockTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.CompoundAssignmentTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.LambdaExpressionTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.ModifiersTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.UnaryTree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.TreePath;
import com.sun.source.util.TreeScanner;
import com.sun.tools.javac.code.Symbol;
import com.sun.tools.javac.tree.JCTree;
import java.lang.annotation.Annotation;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.annotation.processing.ProcessingEnvironment;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Name;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.ArrayType;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.IntersectionType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.type.TypeVariable;
import javax.lang.model.util.Elements;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.checker.signature.qual.FullyQualifiedName;
import org.checkerframework.dataflow.cfg.node.AssignmentNode;
import org.checkerframework.dataflow.cfg.node.Node;
import org.checkerframework.dataflow.expression.ArrayAccess;
import org.checkerframework.dataflow.expression.ArrayCreation;
import org.checkerframework.dataflow.expression.FieldAccess;
import org.checkerframework.dataflow.expression.FormalParameter;
import org.checkerframework.dataflow.expression.JavaExpression;
import org.checkerframework.dataflow.expression.JavaExpressionConverter;
import org.checkerframework.dataflow.expression.JavaExpressionParseException;
import org.checkerframework.dataflow.expression.JavaExpressionScanner;
import org.checkerframework.dataflow.expression.LocalVariable;
import org.checkerframework.dataflow.expression.MethodCall;
import org.checkerframework.dataflow.expression.SuperReference;
import org.checkerframework.dataflow.expression.ThisReference;
import org.checkerframework.dataflow.expression.UnaryOperation;
import org.checkerframework.dataflow.expression.Unknown;
import org.checkerframework.dataflow.expression.ValueLiteral;
import org.checkerframework.framework.source.SourceChecker;
import org.checkerframework.framework.type.AnnotatedTypeFactory;
import org.checkerframework.framework.type.AnnotatedTypeMirror;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedDeclaredType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedExecutableType;
import org.checkerframework.framework.type.AnnotatedTypeParameterBounds;
import org.checkerframework.framework.type.QualifierHierarchy;
import org.checkerframework.framework.type.treeannotator.TreeAnnotator;
import org.checkerframework.framework.type.visitor.AnnotatedTypeScanner;
import org.checkerframework.framework.type.visitor.DoubleAnnotatedTypeScanner;
import org.checkerframework.framework.type.visitor.SimpleAnnotatedTypeScanner;
import org.checkerframework.framework.util.StringToJavaExpression;
import org.checkerframework.javacutil.AnnotationBuilder;
import org.checkerframework.javacutil.AnnotationMirrorSet;
import org.checkerframework.javacutil.AnnotationUtils;
import org.checkerframework.javacutil.BugInCF;
import org.checkerframework.javacutil.ElementUtils;
import org.checkerframework.javacutil.InternalUtils;
import org.checkerframework.javacutil.TreePathUtil;
import org.checkerframework.javacutil.TreeUtils;
import org.checkerframework.javacutil.TypesUtils;
import org.checkerframework.javacutil.trees.DetachedVarSymbol;
import org.plumelib.util.CollectionsP;

/**
 * A class that helps checkers use qualifiers that are represented by annotations with Java
 * expression strings. This class performs the following main functions:
 *
 * <ol>
 *   <li>Converts the expression strings in an {@link AnnotationMirror} {@code am}, by creating a
 *       new annotation whose Java expression elements are the result of the conversion. See {@link
 *       #convertAnnotationMirror(StringToJavaExpression, AnnotationMirror)}, though clients do not
 *       call it (they call other methods in this class, which eventually call it). Subclasses can
 *       specialize this process by overriding methods in this class. Methods in this class always
 *       standardize Java expressions and might additionally viewpoint-adapt or delocalize
 *       expressions. Below is an explanation of each kind of conversion.
 *       <ul>
 *         <li>Standardization: the expressions in the annotations are converted such that two
 *             expression strings that are equivalent are made to be equal. For example, an instance
 *             field f can appear in an expression string as "f" or "this.f"; this class
 *             standardizes both strings to "this.f". All dependent type annotations must be
 *             standardized so that the implementation of {@link
 *             org.checkerframework.framework.type.QualifierHierarchy#isSubtypeShallow(AnnotationMirror,
 *             TypeMirror, AnnotationMirror, TypeMirror)} can assume that two expressions are
 *             equivalent if their string representations are {@code equals()}.
 *         <li>Viewpoint-adaption: converts an expression to some use site. For example, in method
 *             bodies, formal parameter references such as "#2" are converted to the name of the
 *             formal parameter. Another example is that at a method call site, "this" is converted
 *             to the receiver of the method invocation.
 *         <li>Delocalization: removes all expressions with references to local variables that are
 *             not parameters and changes parameters to the "#1" syntax.
 *       </ul>
 *   <li>If any of the conversions above results in an invalid expression, this class changes
 *       invalid expression strings to an error string that includes the reason why the expression
 *       is invalid. For example, {@code @KeyFor("m")} would be changed to {@code @KeyFor("[error
 *       for expression: m; error: m: identifier not found]")} if m is not a valid identifier. This
 *       allows subtyping checks to assume that if two strings are equal and not errors, they
 *       reference the same valid Java expression.
 *   <li>Checks annotated types for error strings that have been added by this class and issues an
 *       error if any are found.
 * </ol>
 *
 * <p>Steps 2 and 3 are separated so that an error is issued only once per invalid expression string
 * rather than every time the expression string is parsed. (The expression string is parsed multiple
 * times because annotated types are created multiple times.)
 */
public class DependentTypesHelper {

  /** AnnotatedTypeFactory. */
  protected final AnnotatedTypeFactory factory;

  /**
   * Maps from an annotation name, the fully-qualified name of its class, to its elements that are
   * Java expressions.
   */
  private final Map<String, List<ExecutableElement>> annoToElements;

  /** This scans an annotated type and returns a list of {@link DependentTypesError}. */
  private final ExpressionErrorCollector expressionErrorCollector = new ExpressionErrorCollector();

  /**
   * This scans the annotated type and replaces any dependent type annotation that has a parse error
   * with the top annotation in the hierarchy.
   */
  protected final ErrorAnnoReplacer errorAnnoReplacer;

  /**
   * A scanner that applies a function to each {@link AnnotationMirror} and replaces it in the given
   * {@code AnnotatedTypeMirror}. (This side-effects the {@code AnnotatedTypeMirror}.)
   */
  private final AnnotatedTypeReplacer annotatedTypeReplacer = new AnnotatedTypeReplacer();

  /**
   * Copies annotations that might have been viewpoint-adapted from the visited type (the first
   * formal parameter of {@code ViewpointAdaptedCopier#visit}) to the second formal parameter.
   */
  protected final ViewpointAdaptedCopier viewpointAdaptedCopier = new ViewpointAdaptedCopier();

  /** The type mirror for java.lang.Object. */
  protected final TypeMirror objectTM;

  /**
   * Creates a {@code DependentTypesHelper}.
   *
   * @param factory annotated type factory
   */
  public DependentTypesHelper(AnnotatedTypeFactory factory) {
    this.factory = factory;
    this.errorAnnoReplacer = new ErrorAnnoReplacer(factory.getQualifierHierarchy());
    this.annoToElements = new HashMap<>();
    for (Class<? extends Annotation> expressionAnno : factory.getSupportedTypeQualifiers()) {
      List<ExecutableElement> elementList =
          getExpressionElements(expressionAnno, factory.getProcessingEnv());
      if (!elementList.isEmpty()) {
        annoToElements.put(expressionAnno.getCanonicalName(), elementList);
      }
    }

    this.objectTM =
        TypesUtils.typeFromClass(Object.class, factory.types, factory.getElementUtils());
  }

  /**
   * Returns true if any qualifier in the type system is a dependent type annotation.
   *
   * @return true if any qualifier in the type system is a dependent type annotation
   */
  public boolean hasDependentAnnotations() {
    return !annoToElements.isEmpty();
  }

  /**
   * Returns a list of the elements in the annotation class that should be interpreted as Java
   * expressions, namely those annotated with {@code @}{@link JavaExpression}.
   *
   * @param clazz annotation class
   * @param env processing environment for getting the ExecutableElement
   * @return a list of the elements in the annotation class that should be interpreted as Java
   *     expressions
   */
  private static List<ExecutableElement> getExpressionElements(
      Class<? extends Annotation> clazz, ProcessingEnvironment env) {
    Method[] methods = clazz.getMethods();
    if (methods == null) {
      return Collections.emptyList();
    }
    List<ExecutableElement> elements = new ArrayList<>();
    for (Method method : methods) {
      org.checkerframework.framework.qual.JavaExpression javaExpressionAnno =
          method.getAnnotation(org.checkerframework.framework.qual.JavaExpression.class);
      if (javaExpressionAnno != null) {
        elements.add(TreeUtils.getMethod(clazz, method.getName(), method.getParameterCount(), env));
      }
    }
    return elements;
  }

  /**
   * Returns the elements of the annotation that are Java expressions.
   *
   * @param am an annotation
   * @return the elements of the annotation that are Java expressions
   */
  private List<ExecutableElement> getListOfExpressionElements(AnnotationMirror am) {
    return annoToElements.getOrDefault(AnnotationUtils.annotationName(am), Collections.emptyList());
  }

  /**
   * Creates a TreeAnnotator that viewpoint-adapts dependent type annotations.
   *
   * @return a new TreeAnnotator that viewpoint-adapts dependent type annotations
   */
  public TreeAnnotator createDependentTypesTreeAnnotator() {
    assert hasDependentAnnotations();
    return new DependentTypesTreeAnnotator(factory, this);
  }

  //
  // Methods that convert annotations
  //

  /** If true, log information about where lambdas are created. */
  // This variable is only set here; edit the source code to modify it.
  private static final boolean debugStringToJavaExpression = false;

  /**
   * Viewpoint-adapts the dependent type annotations on the bounds of the type parameters of the
   * declaration of {@code typeUse} to {@code typeUse}.
   *
   * @param bounds annotated types of the bounds of the type parameters; its elements are
   *     side-effected by this method (but the list itself is not side-effected)
   * @param typeUse a use of a type with type parameter bounds {@code bounds}
   */
  public void atParameterizedTypeUse(
      List<AnnotatedTypeParameterBounds> bounds, TypeElement typeUse) {
    if (!hasDependentAnnotations()) {
      return;
    }

    StringToJavaExpression stringToJavaExpr =
        stringExpr -> StringToJavaExpression.atTypeDecl(stringExpr, typeUse, factory.getChecker());
    if (debugStringToJavaExpression) {
      System.out.printf(
          "atParameterizedTypeUse(%s, %s) created %s%n", bounds, typeUse, stringToJavaExpr);
    }
    for (AnnotatedTypeParameterBounds bound : bounds) {
      convertAnnotatedTypeMirror(stringToJavaExpr, bound.getUpperBound());
      convertAnnotatedTypeMirror(stringToJavaExpr, bound.getLowerBound());
    }
  }

  /**
   * Viewpoint-adapts the dependent type annotations in the methodType to the methodInvocationTree.
   *
   * <p>{@code methodType} has been viewpoint-adapted to the call site, except for any dependent
   * type annotations. This method viewpoint-adapts the dependent type annotations.
   *
   * @param methodType type of the method invocation; is side-effected by this method
   * @param methodInvocationTree use of the method
   */
  public void atMethodInvocation(
      AnnotatedExecutableType methodType, MethodInvocationTree methodInvocationTree) {
    if (!hasDependentAnnotations()) {
      return;
    }
    atInvocation(methodType, methodInvocationTree);
  }

  /**
   * Viewpoint-adapts the dependent type annotations in the constructorType to the newClassTree.
   *
   * <p>{@code constructorType} has been viewpoint-adapted to the call site, except for any
   * dependent type annotations. This method viewpoint-adapts the dependent type annotations.
   *
   * @param constructorType type of the constructor invocation; is side-effected by this method
   * @param newClassTree invocation of the constructor
   */
  public void atConstructorInvocation(
      AnnotatedExecutableType constructorType, NewClassTree newClassTree) {
    if (!hasDependentAnnotations()) {
      return;
    }
    atInvocation(constructorType, newClassTree);
  }

  /**
   * Viewpoint-adapts dependent type annotations in a method or constructor type.
   *
   * <p>{@code methodType} has been viewpoint-adapted to the call site, except for any dependent
   * type annotations. (For example, type variables have been substituted and polymorphic qualifiers
   * have been resolved.) This method viewpoint-adapts the dependent type annotations.
   *
   * @param methodType type of the method or constructor invocation; is side-effected by this method
   * @param tree invocation of the method or constructor
   */
  private void atInvocation(AnnotatedExecutableType methodType, ExpressionTree tree) {
    assert hasDependentAnnotations();
    Element methodElt = TreeUtils.elementFromUse(tree);
    // Because methodType is the type post type variable substitution, it has annotations from
    // both the method declaration and the type arguments at the use of the method. Annotations
    // from type arguments must not be viewpoint-adapted to the call site. For example:
    //   Map<String, String> map = ...;
    //   List<@KeyFor("this.map") String> list = ...;
    //   list.get(0)
    //
    // methodType is @KeyFor("this.map") String get(int)
    // "this.map" must not be viewpoint-adapted to the invocation because it is not from
    // the method declaration, but added during type variable substitution.
    //
    // So this implementation gets the declared type of the method, declaredMethodType,
    // viewpoint-adapts all dependent type annotations in declaredMethodType to the call site,
    // and then copies the viewpoint-adapted annotations from methodType except for types that
    // are replaced by type variable substitution. (Those annotations are viewpoint-adapted
    // before type variable substitution.)

    // The annotations on `declaredMethodType` will be copied to `methodType`.
    AnnotatedExecutableType declaredMethodType =
        (AnnotatedExecutableType) factory.getAnnotatedType(methodElt);
    if (!hasDependentType(declaredMethodType)) {
      return;
    }

    StringToJavaExpression stringToJavaExpr;
    if (tree instanceof MethodInvocationTree mit) {
      stringToJavaExpr =
          stringExpr ->
              StringToJavaExpression.atMethodInvocation(stringExpr, mit, factory.getChecker());
      if (debugStringToJavaExpression) {
        System.out.printf(
            "atInvocation(%s, %s) 1 created %s%n",
            methodType, TreeUtils.toStringTruncated(tree, 65), stringToJavaExpr);
      }
    } else if (tree instanceof NewClassTree nct) {
      stringToJavaExpr =
          stringExpr ->
              StringToJavaExpression.atConstructorInvocation(stringExpr, nct, factory.getChecker());
      if (debugStringToJavaExpression) {
        System.out.printf(
            "atInvocation(%s, %s) 2 created %s%n",
            methodType, TreeUtils.toStringTruncated(tree, 65), stringToJavaExpr);
      }
    } else {
      throw new BugInCF("Unexpected tree: %s kind: %s", tree, tree.getKind());
    }
    convertAnnotatedTypeMirror(stringToJavaExpr, declaredMethodType);
    this.viewpointAdaptedCopier.visit(declaredMethodType, methodType);
  }

  /**
   * Viewpoint-adapts the Java expressions in annotations written on a field declaration to the use
   * at {@code fieldAccess}.
   *
   * @param type its type; is side-effected by this method
   * @param fieldAccess a field access
   */
  public void atFieldAccess(AnnotatedTypeMirror type, MemberSelectTree fieldAccess) {
    if (!hasDependentType(type)) {
      return;
    }

    StringToJavaExpression stringToJavaExpr =
        stringExpr ->
            StringToJavaExpression.atFieldAccess(stringExpr, fieldAccess, factory.getChecker());
    if (debugStringToJavaExpression) {
      System.out.printf(
          "atFieldAccess(%s, %s) created %s%n",
          type, TreeUtils.toStringTruncated(fieldAccess, 65), stringToJavaExpr);
    }
    convertAnnotatedTypeMirror(stringToJavaExpr, type);
  }

  /**
   * Viewpoint-adapts the Java expressions in annotations written on the signature of the method
   * declaration (for example, a return type) to the body of the method. This means the parameter
   * syntax, e.g., "#2", is converted to the name of the parameter.
   *
   * @param atm a type at the method signature; is side-effected by this method
   * @param methodDeclTree a method declaration
   */
  public void atMethodBody(AnnotatedTypeMirror atm, MethodTree methodDeclTree) {
    if (!hasDependentType(atm)) {
      return;
    }

    StringToJavaExpression stringToJavaExpr =
        stringExpr ->
            StringToJavaExpression.atMethodBody(stringExpr, methodDeclTree, factory.getChecker());
    if (debugStringToJavaExpression) {
      System.out.printf(
          "atMethodBody(%s, %s) 1 created %s%n",
          atm, TreeUtils.toStringTruncated(methodDeclTree, 65), stringToJavaExpr);
    }
    convertAnnotatedTypeMirror(stringToJavaExpr, atm);
  }

  /**
   * Standardizes the Java expressions in annotations to a type declaration.
   *
   * @param type the type of the type declaration; is side-effected by this method
   * @param typeElt the element of the type declaration
   */
  public void atTypeDecl(AnnotatedTypeMirror type, TypeElement typeElt) {
    if (!hasDependentType(type)) {
      return;
    }

    StringToJavaExpression stringToJavaExpr =
        stringExpr -> StringToJavaExpression.atTypeDecl(stringExpr, typeElt, factory.getChecker());
    if (debugStringToJavaExpression) {
      System.out.printf("atTypeDecl(%s, %s) created %s%n", type, typeElt, stringToJavaExpr);
    }
    convertAnnotatedTypeMirror(stringToJavaExpr, type);
  }

  /** A set containing {@link Tree.Kind#METHOD} and {@link Tree.Kind#LAMBDA_EXPRESSION}. */
  private static final Set<Tree.Kind> METHOD_OR_LAMBDA =
      EnumSet.of(Tree.Kind.METHOD, Tree.Kind.LAMBDA_EXPRESSION);

  /**
   * Standardizes the Java expressions in annotations in a variable declaration. Converts the
   * parameter syntax, e.g., "#1", to the parameter name.
   *
   * @param type the type of the variable declaration; is side-effected by this method
   * @param declarationTree the variable declaration
   * @param variableElt the element of the variable declaration
   */
  public void atVariableDeclaration(
      AnnotatedTypeMirror type, Tree declarationTree, VariableElement variableElt) {
    if (!hasDependentType(type)) {
      return;
    }

    TreePath pathToVariableDecl = factory.getPath(declarationTree);
    if (pathToVariableDecl == null) {
      // If this is a synthetic created by dataflow, the path will be null.
      return;
    }

    switch (variableElt.getKind()) {
      case PARAMETER -> {
        TreePath pathTillEnclTree =
            TreePathUtil.pathTillOfKind(pathToVariableDecl, METHOD_OR_LAMBDA);
        if (pathTillEnclTree == null) {
          throw new BugInCF("no enclosing method or lambda found for " + variableElt);
        }
        Tree enclTree = pathTillEnclTree.getLeaf();

        if (enclTree instanceof MethodTree methodDeclTree) {
          StringToJavaExpression stringToJavaExpr =
              stringExpr ->
                  StringToJavaExpression.atMethodBody(
                      stringExpr, methodDeclTree, factory.getChecker());
          if (debugStringToJavaExpression) {
            System.out.printf(
                "atVariableDeclaration(%s, %s, %s) 1 created %s%n",
                type,
                TreeUtils.toStringTruncated(declarationTree, 65),
                variableElt,
                stringToJavaExpr);
          }
          convertAnnotatedTypeMirror(stringToJavaExpr, type);
        } else {
          // Lambdas can use local variables defined in the enclosing method, so allow
          // identifiers to be locals in scope at the location of the lambda.
          StringToJavaExpression stringToJavaExpr =
              stringExpr ->
                  StringToJavaExpression.atLambdaParameter(
                      stringExpr,
                      (LambdaExpressionTree) enclTree,
                      pathToVariableDecl.getParentPath(),
                      factory.getChecker());
          if (debugStringToJavaExpression) {
            System.out.printf(
                "atVariableDeclaration(%s, %s, %s) 2 created %s%n",
                type,
                TreeUtils.toStringTruncated(declarationTree, 65),
                variableElt,
                stringToJavaExpr);
          }
          convertAnnotatedTypeMirror(stringToJavaExpr, type);
        }
      }
      case BINDING_VARIABLE, LOCAL_VARIABLE, RESOURCE_VARIABLE, EXCEPTION_PARAMETER -> {
        StringToJavaExpression stringToJavaExprVar =
            stringExpr ->
                StringToJavaExpression.atPath(stringExpr, pathToVariableDecl, factory.getChecker());
        if (debugStringToJavaExpression) {
          System.out.printf(
              "atVariableDeclaration(%s, %s, %s) 3 created %s%n",
              type,
              TreeUtils.toStringTruncated(declarationTree, 65),
              variableElt,
              stringToJavaExprVar);
        }
        convertAnnotatedTypeMirror(stringToJavaExprVar, type);
      }
      case FIELD, ENUM_CONSTANT -> {
        StringToJavaExpression stringToJavaExprField =
            stringExpr ->
                StringToJavaExpression.atFieldDecl(stringExpr, variableElt, factory.getChecker());
        if (debugStringToJavaExpression) {
          System.out.printf(
              "atVariableDeclaration(%s, %s, %s) 4 created %s%n",
              type,
              TreeUtils.toStringTruncated(declarationTree, 65),
              variableElt,
              stringToJavaExprField);
        }
        convertAnnotatedTypeMirror(stringToJavaExprField, type);
      }
      default ->
          throw new BugInCF(
              "unexpected element kind " + variableElt.getKind() + " for " + variableElt);
    }
  }

  /**
   * Standardizes the Java expressions in annotations written in the {@code expressionTree}. Also,
   * converts the parameter syntax, e.g., "#1", to the parameter name.
   *
   * <p>{@code expressionTree} must be an expression that can contain explicitly written
   * annotations, namely a {@link NewClassTree}, {@link com.sun.source.tree.NewArrayTree}, or {@link
   * com.sun.source.tree.TypeCastTree}. For example, this method standardizes the {@code KeyFor}
   * annotation in {@code (@KeyFor("map") String) key }.
   *
   * @param annotatedType its type; is side-effected by this method
   * @param expressionTree a {@link NewClassTree}, {@link com.sun.source.tree.NewArrayTree}, or
   *     {@link com.sun.source.tree.TypeCastTree}
   */
  public void atExpression(AnnotatedTypeMirror annotatedType, ExpressionTree expressionTree) {
    if (!hasDependentType(annotatedType)) {
      return;
    }

    TreePath path = factory.getPath(expressionTree);
    if (path == null) {
      return;
    }
    StringToJavaExpression stringToJavaExpr =
        stringExpr -> StringToJavaExpression.atPath(stringExpr, path, factory.getChecker());
    if (debugStringToJavaExpression) {
      System.out.printf(
          "atExpression(%s, %s) created %s%n",
          annotatedType, TreeUtils.toStringTruncated(expressionTree, 65), stringToJavaExpr);
    }
    convertAnnotatedTypeMirror(stringToJavaExpr, annotatedType);
  }

  /**
   * Standardizes the Java expressions in annotations in a type. Converts the parameter syntax,
   * e.g., "#2", to the parameter name.
   *
   * @param type the type to standardize; is side-effected by this method
   * @param elt the element whose type is {@code type}
   */
  public void atLocalVariable(AnnotatedTypeMirror type, Element elt) {
    if (!hasDependentType(type)) {
      return;
    }

    switch (elt.getKind()) {
      case PARAMETER, LOCAL_VARIABLE, RESOURCE_VARIABLE, EXCEPTION_PARAMETER -> {
        Tree declarationTree = factory.declarationFromElement(elt);
        if (declarationTree == null) {
          if (elt.getKind() == ElementKind.PARAMETER) {
            // The tree might be null when
            // org.checkerframework.framework.flow.CFAbstractTransfer.getValueFromFactory() gets the
            // assignment context for a pseudo assignment of an argument to a method
            // parameter.
            return;
          }
          throw new BugInCF(this.getClass() + ": tree not found");
        } else if (TreeUtils.typeOf(declarationTree) == null) {
          // org.checkerframework.framework.flow.CFAbstractTransfer.getValueFromFactory()
          // gets the assignment context for a pseudo assignment of an argument to a
          // method parameter.
          return;
        }

        atVariableDeclaration(type, declarationTree, (VariableElement) elt);
        return;
      }
      default -> {} // It's not a local variable (it might be METHOD, CONSTRUCTOR, CLASS, or
        // INTERFACE, for example), so there is nothing to do.
    }
  }

  /** Thrown when a non-parameter local variable is found. */
  @SuppressWarnings("serial")
  private static class FoundLocalVarException extends RuntimeException {
    /** Creates a FoundLocalVarException. */
    public FoundLocalVarException() {}
  }

  /**
   * Viewpoint-adapts all dependent type annotations to the method declaration, {@code
   * methodDeclTree}. This method changes occurrences of formal parameter names to the "#2" syntax,
   * and it removes expressions that contain other local variables.
   *
   * <p>If a Java expression in {@code atm} references local variables (other than formal
   * parameters), the expression is removed from the annotation. This could result in dependent type
   * annotations with empty lists of expressions. If this is a problem, a subclass can override
   * {@link #buildAnnotation(AnnotationMirror, Map)} to do something besides creating an annotation
   * with an empty list.
   *
   * @param atm type to viewpoint-adapt; is side-effected by this method
   * @param methodDeclTree the method declaration to which the annotations are viewpoint-adapted
   */
  public void delocalize(AnnotatedTypeMirror atm, MethodTree methodDeclTree) {
    if (!hasDependentType(atm)) {
      return;
    }

    TreePath pathToMethodDecl = factory.getPath(methodDeclTree);
    ExecutableElement methodElement = TreeUtils.elementFromDeclaration(methodDeclTree);
    List<FormalParameter> parameters = JavaExpression.getFormalParameters(methodElement);
    List<JavaExpression> paramsAsLocals =
        JavaExpression.getParametersAsLocalVariables(methodElement);

    StringToJavaExpression stringToJavaExpr =
        expression -> {
          JavaExpression javaExpr;
          try {
            javaExpr =
                StringToJavaExpression.atPath(expression, pathToMethodDecl, factory.getChecker());
          } catch (JavaExpressionParseException ex) {
            return null;
          }
          JavaExpressionConverter jec =
              new JavaExpressionConverter() {
                @Override
                protected JavaExpression visitLocalVariable(
                    LocalVariable localVarExpr, Void unused) {
                  int index = paramsAsLocals.indexOf(localVarExpr);
                  if (index == -1) {
                    throw new FoundLocalVarException();
                  }
                  return parameters.get(index);
                }
              };
          try {
            return jec.convert(javaExpr);
          } catch (FoundLocalVarException ex) {
            return null;
          }
        };
    if (debugStringToJavaExpression) {
      System.out.printf(
          "delocalize(%s, %s) created %s%n",
          atm, TreeUtils.toStringTruncated(methodDeclTree, 65), stringToJavaExpr);
    }
    convertAnnotatedTypeMirror(stringToJavaExpr, atm);
  }

  /**
   * Delocalizes dependent type annotations in {@code atm} so that they can be placed on the
   * declaration of the given method or constructor being invoked. Used by whole-program inference
   * to infer dependent types for method/constructor parameters based on the actual arguments used
   * at call sites.
   *
   * @param atm the annotated type mirror to delocalize
   * @param invocationTree the method or constructor invocation
   * @param arguments the actual arguments to the method or constructor
   * @param receiver the actual receiver, if there was one; null if not
   * @param methodElt the declaration of the method or constructor being invoked
   */
  public void delocalizeAtCallsite(
      AnnotatedTypeMirror atm,
      Tree invocationTree,
      List<Node> arguments,
      @Nullable Node receiver,
      ExecutableElement methodElt) {

    // TODO: this method should also take the receiver parameter, if there was one at the
    // callsite, as an argument. Before it does, WPI needs to infer receiver types from
    // callsites.

    if (!hasDependentType(atm)) {
      return;
    }

    // For use in stringToJavaExpr below, to avoid re-computation. Especially
    // important for the TreePath, which is expensive to compute.
    List<JavaExpression> argsAsExprs = CollectionsP.mapList(LocalVariable::fromNode, arguments);
    JavaExpression receiverAsExpr = receiver == null ? null : LocalVariable.fromNode(receiver);
    TreePath path = factory.getPath(invocationTree);

    StringToJavaExpression stringToJavaExpr =
        stringExpr -> {
          JavaExpression expr =
              StringToJavaExpression.atPath(stringExpr, path, factory.getChecker());
          JavaExpressionConverter jec =
              new JavaExpressionConverter() {
                @Override
                public JavaExpression convert(JavaExpression javaExpr) {
                  // if javaExpr is an argument to the method,
                  // then return formal parameter expression.
                  int index = argsAsExprs.indexOf(javaExpr);
                  if (index != -1) {
                    return FormalParameter.getFormalParameters(methodElt).get(index);
                  }
                  if (javaExpr.equals(receiverAsExpr)) {
                    return new ThisReference(ElementUtils.enclosingTypeElement(methodElt).asType());
                  }
                  return super.convert(javaExpr);
                }

                // Local variables and this references at the call site that do not
                // correspond to any parameter need to be removed from the dependent
                // type annotation, which returning null from these methods
                // accomplishes.
                @Override
                public JavaExpression visitLocalVariable(LocalVariable local, Void unused) {
                  throw new FoundLocalVarException();
                }

                @Override
                public JavaExpression visitThisReference(ThisReference thisRef, Void unused) {
                  throw new FoundLocalVarException();
                }

                @Override
                public JavaExpression visitSuperReference(SuperReference superRef, Void unused) {
                  throw new FoundLocalVarException();
                }
              };

          try {
            return jec.convert(expr);
          } catch (FoundLocalVarException ex) {
            return null;
          }
        };

    convertAnnotatedTypeMirror(stringToJavaExpr, atm);
  }

  /**
   * Calls {@link #convertAnnotationMirror(StringToJavaExpression, AnnotationMirror)} on each
   * annotation mirror on type with {@code stringToJavaExpr}, and replaces the annotation with the
   * one created by {@code convertAnnotationMirror}, if it's not null. If it is null, the original
   * annotation is used. See {@link #convertAnnotationMirror(StringToJavaExpression,
   * AnnotationMirror)} for more details.
   *
   * @param stringToJavaExpr function to convert a string to a {@link JavaExpression}
   * @param type the type that is side-effected by this method
   */
  protected void convertAnnotatedTypeMirror(
      StringToJavaExpression stringToJavaExpr, AnnotatedTypeMirror type) {
    this.annotatedTypeReplacer.visit(type, anno -> convertAnnotationMirror(stringToJavaExpr, anno));
  }

  /**
   * Given an annotation {@code anno}, this method builds a new annotation with the Java expressions
   * transformed according to {@code stringToJavaExpr}. If {@code anno} is not a dependent type
   * annotation, {@code null} is returned.
   *
   * <p>If {@code stringToJavaExpr} returns {@code null}, then that expression is removed from the
   * returned annotation.
   *
   * <p>Instead of overriding this method, subclasses can override the following methods to change
   * the behavior of this class:
   *
   * <ul>
   *   <li>{@link #shouldPassThroughExpression(String)}: to control which expressions are skipped.
   *       If this method returns true, then the expression string is not parsed and is included in
   *       the new annotation unchanged.
   *   <li>{@link #transform(JavaExpression)}: to make changes to the JavaExpression produced by
   *       {@code stringToJavaExpr}.
   *   <li>{@link #buildAnnotation(AnnotationMirror, Map)}: to change the annotation returned by
   *       this method.
   * </ul>
   *
   * @param stringToJavaExpr function that converts strings to {@code JavaExpression}s
   * @param anno annotation mirror
   * @return an annotation created by applying {@code stringToJavaExpr} to all expression strings in
   *     {@code anno}, or null if there would be no effect
   */
  public @Nullable AnnotationMirror convertAnnotationMirror(
      StringToJavaExpression stringToJavaExpr, AnnotationMirror anno) {
    if (!isExpressionAnno(anno)) {
      return null;
    }

    Map<ExecutableElement, List<JavaExpression>> newElements = new HashMap<>();
    for (ExecutableElement element : getListOfExpressionElements(anno)) {
      List<String> expressionStrings =
          AnnotationUtils.getElementValueArray(
              anno, element, String.class, Collections.emptyList());
      List<JavaExpression> javaExprs = new ArrayList<>(expressionStrings.size());
      newElements.put(element, javaExprs);
      for (String expression : expressionStrings) {
        JavaExpression result;
        if (shouldPassThroughExpression(expression)) {
          result = new PassThroughExpression(objectTM, expression);
        } else {
          try {
            result = stringToJavaExpr.toJavaExpression(expression);
            FieldAccess hidden = result == null ? null : hiddenFieldAccess(result);
            if (hidden != null) {
              // The annotation will contain only the string representation of `result`, which
              // denotes the hiding field.
              VariableElement field = hidden.getField();
              result =
                  createError(
                      result.toString(),
                      String.format(
                          "%s does not denote field %s of %s, which another field hides",
                          hidden, field, field.getEnclosingElement()));
            }
          } catch (JavaExpressionParseException e) {
            result = createError(expression, e);
          }
        }

        if (result != null) {
          result = transform(result);
          javaExprs.add(result);
        }
      }
    }
    return buildAnnotation(anno, newElements);
  }

  /**
   * Returns a subexpression of {@code expr} that accesses a hidden field, so that its string
   * representation denotes the hiding field instead. Returns null if there is none.
   *
   * <p>For example, suppose that class {@code Child} declares a field {@code arr} that hides the
   * field {@code arr} of its superclass {@code Base}. If a method {@code m} of {@code Child} has a
   * parameter of type {@code @LTLengthOf("super.arr")}, then at a call {@code other.m(i)},
   * viewpoint adaptation yields an access of {@code Base}'s field on {@code other}. Its string
   * representation is {@code other.arr}, which denotes {@code Child}'s field.
   *
   * @param expr an expression
   * @return a subexpression that accesses a hidden field, or null if there is none
   */
  private static @Nullable FieldAccess hiddenFieldAccess(JavaExpression expr) {
    List<FieldAccess> found = new ArrayList<>(0);
    new JavaExpressionScanner<Void>() {
      @Override
      protected Void visitFieldAccess(FieldAccess fieldAccess, Void unused) {
        // The string representation of a static field access names the class that declares it.
        if (!fieldAccess.isStatic()
            && isHiddenIn(
                fieldAccess.getField(), classOfType(fieldAccess.getReceiver().getType()))) {
          found.add(fieldAccess);
        }
        return super.visitFieldAccess(fieldAccess, unused);
      }
    }.scan(expr, null);
    return found.isEmpty() ? null : found.get(0);
  }

  /**
   * Returns the class in which to start looking up a field of an expression of the given type.
   *
   * @param type a type
   * @return the class in which to start looking up a field of an expression of type {@code type},
   *     or null if there is none
   */
  protected static @Nullable TypeElement classOfType(TypeMirror type) {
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
  protected static boolean isHiddenIn(VariableElement field, @Nullable TypeElement type) {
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
   * This method is for subclasses to override to change JavaExpressions in some way before they are
   * inserted into new annotations. This method is called after parsing and viewpoint-adaptation
   * have occurred. {@code javaExpr} might be a {@link DependentTypesHelper.PassThroughExpression}.
   *
   * <p>If {@code null} is returned, then the expression is not added to the new annotation.
   *
   * <p>The default implementation returns the argument, but subclasses can override it.
   *
   * @param javaExpr a JavaExpression
   * @return a transformed JavaExpression, or {@code null} if no transformation exists
   */
  protected @Nullable JavaExpression transform(JavaExpression javaExpr) {
    return javaExpr;
  }

  /**
   * Returns true if {@code expression} should be passed to the new annotation unchanged. If this
   * method returns true, the {@code expression} is not parsed.
   *
   * <p>The default implementation returns true if the {@code expression} is an expression error
   * according to {@link DependentTypesError#isExpressionError(String)}. Subclasses can override
   * this method to add additional logic.
   *
   * @param expression an expression string in a dependent types annotation
   * @return true if {@code expression} should be passed through unchanged to the new annotation
   */
  protected boolean shouldPassThroughExpression(String expression) {
    return DependentTypesError.isExpressionError(expression);
  }

  /**
   * Creates a new annotation of the same type as {@code originalAnno} using the provided {@code
   * elementMap}.
   *
   * @param originalAnno the annotation passed to {@link
   *     #convertAnnotationMirror(StringToJavaExpression, AnnotationMirror)} (this method is a
   *     helper method for {@link #convertAnnotationMirror(StringToJavaExpression,
   *     AnnotationMirror)})
   * @param elementMap a mapping from elements of {@code originalAnno} to {@code JavaExpression}s
   * @return an annotation created from {@code elementMap}
   */
  protected AnnotationMirror buildAnnotation(
      AnnotationMirror originalAnno, Map<ExecutableElement, List<JavaExpression>> elementMap) {
    AnnotationBuilder builder =
        new AnnotationBuilder(
            factory.getProcessingEnv(), AnnotationUtils.annotationName(originalAnno));
    builder.copyElementValuesFromAnnotation(originalAnno, elementMap.keySet());
    for (Map.Entry<ExecutableElement, List<JavaExpression>> entry : elementMap.entrySet()) {
      List<String> strings = CollectionsP.mapList(JavaExpression::toString, entry.getValue());
      builder.setValue(entry.getKey(), strings);
    }
    return builder.build();
  }

  /**
   * A {@link JavaExpression} that does not represent a {@link JavaExpression}, but rather allows an
   * expression string to be converted to a JavaExpression and then to a string without parsing.
   */
  static class PassThroughExpression extends Unknown {
    /** Some string. */
    public final String string;

    /**
     * Creates a PassThroughExpression.
     *
     * @param type some type
     * @param string the string to convert to a JavaExpression
     */
    public PassThroughExpression(TypeMirror type, String string) {
      super(type);
      this.string = string;
    }

    @Override
    public String toString() {
      return string;
    }
  }

  /**
   * Creates a {@link JavaExpression} representing the exception thrown when parsing {@code
   * expression}.
   *
   * @param expression an expression that caused {@code e} when parsed
   * @param e the exception thrown when parsing {@code expression}
   * @return a Java expression
   */
  protected PassThroughExpression createError(String expression, JavaExpressionParseException e) {
    return new PassThroughExpression(objectTM, new DependentTypesError(expression, e).toString());
  }

  /**
   * Creates a {@link JavaExpression} representing the error caused when parsing {@code expression}.
   *
   * @param expression an expression that caused {@code error} when parsed
   * @param error the error message caused by {@code expression}
   * @return a Java expression
   */
  protected PassThroughExpression createError(String expression, String error) {
    return new PassThroughExpression(
        objectTM, new DependentTypesError(expression, error).toString());
  }

  /**
   * Applies the passed function to each annotation in the given {@link AnnotatedTypeMirror}. If the
   * function returns a non-null annotation, then the original annotation is replaced with the
   * result. If the function returns null, the original annotation is retained.
   */
  private static final class AnnotatedTypeReplacer
      extends AnnotatedTypeScanner<Void, Function<AnnotationMirror, AnnotationMirror>> {

    /** Creates a new AnnotatedTypeReplacer. */
    AnnotatedTypeReplacer() {}

    @Override
    public Void visitTypeVariable(
        AnnotatedTypeMirror.AnnotatedTypeVariable type,
        Function<AnnotationMirror, AnnotationMirror> func) {
      if (visitedNodes.containsKey(type)) {
        return visitedNodes.get(type);
      }
      visitedNodes.put(type, null);

      // If the type variable has a primary annotation, then it is viewpoint-adapted before
      // this method is called.  The viewpoint-adapted primary annotation was already copied
      // to the upper and lower bounds.  These annotations cannot be viewpoint-adapted again,
      // so remove them, viewpoint-adapt any other annotations in the bound, and then add them
      // back.
      AnnotationMirrorSet primarys = type.getPrimaryAnnotations();
      type.getLowerBound().removePrimaryAnnotations(primarys);
      Void r = scan(type.getLowerBound(), func);
      type.getLowerBound().addAnnotations(primarys);
      visitedNodes.put(type, r);

      type.getUpperBound().removePrimaryAnnotations(primarys);
      r = scanAndReduce(type.getUpperBound(), func, r);
      type.getUpperBound().addAnnotations(primarys);
      visitedNodes.put(type, r);
      return r;
    }

    @Override
    protected Void scan(
        AnnotatedTypeMirror type, Function<AnnotationMirror, AnnotationMirror> func) {
      if (visitedNodes.containsKey(type)) {
        return null;
      }
      for (AnnotationMirror anno : new AnnotationMirrorSet(type.getPrimaryAnnotations())) {
        AnnotationMirror newAnno = func.apply(anno);
        if (newAnno != null) {
          // This code must remove and then add, rather than call `replace`, because a
          // type may have multiple annotations with the same class, but different
          // elements.  (This is a bug; see
          // https://github.com/typetools/checker-framework/issues/4451 .)
          // AnnotatedTypeMirror#replace only removes one annotation that is in the same
          // hierarchy as the passed argument.
          type.removePrimaryAnnotation(anno);
          type.addAnnotation(newAnno);
        }
      }
      return super.scan(type, func);
    }
  }

  //
  // Methods that check and report errors
  //

  /**
   * Reports an expression.unparsable error for each Java expression in the given type that is an
   * expression error string.
   *
   * @param atm annotated type to check for expression errors
   * @param errorTree the tree at which to report any found errors
   */
  public void checkTypeForErrorExpressions(AnnotatedTypeMirror atm, Tree errorTree) {
    if (!hasDependentAnnotations()) {
      return;
    }

    List<DependentTypesError> errors = expressionErrorCollector.visit(atm);
    if (errors.isEmpty()) {
      return;
    }

    // Report the error at the type rather than at the variable.
    if (errorTree instanceof VariableTree) {
      Tree typeTree = ((VariableTree) errorTree).getType();
      // Don't report the error at the type if the type is not present in source code.
      if (typeTree != null && ((JCTree) typeTree).getPreferredPosition() != -1) {
        ModifiersTree modifiers = ((VariableTree) errorTree).getModifiers();
        errorTree = typeTree;
        for (AnnotationTree annoTree : modifiers.getAnnotations()) {
          String annoString = annoTree.toString();
          for (String annoName : annoToElements.keySet()) {
            // TODO: Simple string containment seems too simplistic.  At least check for
            // a word boundary.
            if (annoString.contains(annoName)) {
              errorTree = annoTree;
              break;
            }
          }
        }
      }
    }
    reportErrors(errorTree, errors);
  }

  /**
   * Reports the given errors as "expression.unparsable".
   *
   * @param errorTree where to report the errors
   * @param errors the errors to report
   */
  protected void reportErrors(Tree errorTree, List<DependentTypesError> errors) {
    SourceChecker checker = factory.getChecker();
    for (DependentTypesError dte : errors) {
      checker.reportError(errorTree, "expression.unparsable", dte.format());
    }
  }

  /**
   * Returns a list of {@link DependentTypesError}s for all the Java expression elements of the
   * annotation that are an error string as specified by DependentTypesError#isExpressionError.
   *
   * @param am an annotation
   * @return a list of {@link DependentTypesError}s for the error strings in the given annotation
   */
  private List<DependentTypesError> errorElements(AnnotationMirror am) {
    assert hasDependentAnnotations();

    List<DependentTypesError> errors = new ArrayList<>();

    for (ExecutableElement element : getListOfExpressionElements(am)) {
      // It's always an array, not a single value, because @JavaExpression may only be written
      // on an annotation element of type String[].
      List<String> value =
          AnnotationUtils.getElementValueArray(am, element, String.class, Collections.emptyList());
      for (String v : value) {
        if (DependentTypesError.isExpressionError(v)) {
          errors.add(DependentTypesError.unparse(v));
        }
      }
    }
    return errors;
  }

  /**
   * Returns true if an element of the given annotation that is a Java expression (an element that
   * is annotated with {@code @JavaExpression}) contains a string that represents an error in a Java
   * expression (see {@link DependentTypesError#isExpressionError}). Returns false for an annotation
   * that has no such element.
   *
   * <p>Unlike {@link #errorElements}, this method does not decode the error strings, so it does not
   * fail for an error string that {@link DependentTypesError#unparse} cannot decode, such as one
   * whose expression contains a newline.
   *
   * @param am an annotation
   * @return true if a Java expression element of {@code am} contains an expression error string
   */
  public boolean hasExpressionError(AnnotationMirror am) {
    if (!hasDependentAnnotations() || !isExpressionAnno(am)) {
      return false;
    }
    for (ExecutableElement element : getListOfExpressionElements(am)) {
      List<String> value =
          AnnotationUtils.getElementValueArray(am, element, String.class, Collections.emptyList());
      for (String v : value) {
        if (DependentTypesError.isExpressionError(v)) {
          return true;
        }
      }
    }
    return false;
  }

  /**
   * Reports a flowexpr.parse.error error for each Java expression in the given annotation that is
   * an expression error string.
   *
   * @param annotation annotation to check
   * @param errorTree location at which to issue errors
   */
  public void checkAnnotationForErrorExpressions(AnnotationMirror annotation, Tree errorTree) {
    if (!hasDependentAnnotations()) {
      return;
    }

    List<DependentTypesError> errors = errorElements(annotation);
    if (errors.isEmpty()) {
      return;
    }
    SourceChecker checker = factory.getChecker();
    for (DependentTypesError error : errors) {
      checker.reportError(errorTree, "flowexpr.parse.error", error);
    }
  }

  /**
   * Reports an expression.unparsable error for each Java expression in the given class declaration
   * AnnotatedTypeMirror that is an expression error string. Note that this reports errors in the
   * class declaration itself, not the body or extends/implements clauses.
   *
   * @param classTree class to check
   * @param type annotated type of the class
   */
  public void checkClassForErrorExpressions(ClassTree classTree, AnnotatedDeclaredType type) {
    if (!hasDependentAnnotations()) {
      return;
    }

    // TODO: check that invalid annotations in type variable bounds are properly
    // formatted. They are part of the type, but the output isn't nicely formatted.
    checkTypeForErrorExpressions(type, classTree);
  }

  /**
   * Reports an expression.unparsable error for each Java expression in the method declaration
   * AnnotatedTypeMirror that is an expression error string.
   *
   * @param methodDeclTree method to check
   * @param type annotated type of the method
   */
  public void checkMethodForErrorExpressions(
      MethodTree methodDeclTree, AnnotatedExecutableType type) {
    if (!hasDependentAnnotations()) {
      return;
    }

    // Parameters and receivers are checked by visitVariable
    // So only type parameters and return type need to be checked here.

    checkTypeVariablesForErrorExpressions(methodDeclTree, type);
    // Check return type
    if (type.getReturnType().getKind() != TypeKind.VOID) {
      AnnotatedTypeMirror returnType = factory.getMethodReturnType(methodDeclTree);
      Tree treeForError =
          TreeUtils.isConstructor(methodDeclTree) ? methodDeclTree : methodDeclTree.getReturnType();
      checkTypeForErrorExpressions(returnType, treeForError);
    }
  }

  /**
   * Reports an expression.unparsable error for each Java expression in the given type variables
   * that is an expression error string.
   *
   * @param tree a method declaration
   * @param methodType annotated type of the method
   */
  private void checkTypeVariablesForErrorExpressions(
      MethodTree tree, AnnotatedExecutableType methodType) {
    for (int i = 0; i < methodType.getTypeVariables().size(); i++) {
      AnnotatedTypeMirror atm = methodType.getTypeVariables().get(i);
      StringToJavaExpression stringToJavaExpr =
          stringExpr -> StringToJavaExpression.atMethodBody(stringExpr, tree, factory.getChecker());
      if (debugStringToJavaExpression) {
        System.out.printf(
            "checkTypeVariablesForErrorExpressions(%s, %s) created %s%n",
            tree, methodType, stringToJavaExpr);
      }
      convertAnnotatedTypeMirror(stringToJavaExpr, atm);
      checkTypeForErrorExpressions(atm, tree.getTypeParameters().get(i));
    }
  }

  /**
   * Returns true if {@code am} is an expression annotation, that is, an annotation whose element is
   * a Java expression.
   *
   * @param am an annotation
   * @return true if {@code am} is an expression annotation
   */
  private boolean isExpressionAnno(AnnotationMirror am) {
    if (!hasDependentAnnotations()) {
      return false;
    }
    return annoToElements.containsKey(AnnotationUtils.annotationName(am));
  }

  /**
   * Checks all dependent type annotations in the given annotated type to see if the expression
   * string is an error string as specified by DependentTypesError#isExpressionError. If the
   * annotated type has any errors, then a non-empty list of {@link DependentTypesError} is
   * returned.
   */
  private final class ExpressionErrorCollector
      extends SimpleAnnotatedTypeScanner<List<DependentTypesError>, Void> {

    /** Creates an ExpressionErrorCollector. */
    private ExpressionErrorCollector() {
      super(
          (AnnotatedTypeMirror type, Void aVoid) -> {
            List<DependentTypesError> errors = new ArrayList<>();
            for (AnnotationMirror am : type.getPrimaryAnnotations()) {
              if (isExpressionAnno(am)) {
                errors.addAll(errorElements(am));
              }
            }
            return errors;
          },
          DependentTypesHelper::concatenate,
          Collections.emptyList());
    }
  }

  /**
   * Replaces a dependent type annotation with a parser error with the top qualifier in the
   * hierarchy.
   */
  protected final class ErrorAnnoReplacer extends SimpleAnnotatedTypeScanner<Void, Void> {

    /**
     * Creates an ErrorAnnoReplacer.
     *
     * @param qh the qualifier hierarchy
     */
    private ErrorAnnoReplacer(QualifierHierarchy qh) {
      super((AnnotatedTypeMirror type, Void aVoid) -> {
        AnnotationMirrorSet replacementAnnos = null;
        for (AnnotationMirror am : type.getPrimaryAnnotations()) {
          if (isExpressionAnno(am) && !errorElements(am).isEmpty()) {
            if (replacementAnnos == null) {
              replacementAnnos = new AnnotationMirrorSet();
            }
            replacementAnnos.add(qh.getTopAnnotation(am));
          }
        }

        if (replacementAnnos != null) {
          type.replaceAnnotations(replacementAnnos);
        }
        return null;
      });
    }
  }

  /**
   * Appends list2 to list1 in a new list. If either list is empty, returns the other. Thus, the
   * result might be aliased to one of the arguments, and the client should only read, not write
   * into, the result.
   *
   * @param list1 a list
   * @param list2 a list
   * @return the lists, concatenated
   */
  private static List<DependentTypesError> concatenate(
      List<DependentTypesError> list1, List<DependentTypesError> list2) {
    if (list1.isEmpty()) {
      return list2;
    } else if (list2.isEmpty()) {
      return list1;
    }
    List<DependentTypesError> newList = new ArrayList<>(list1.size() + list2.size());
    newList.addAll(list1);
    newList.addAll(list2);
    return newList;
  }

  /**
   * The underlying type of the second parameter is the result of applying type variable
   * substitution to the visited type (the first parameter). This class copies annotations from the
   * visited type to the second formal parameter except for annotations on types that have been
   * substituted.
   */
  protected final class ViewpointAdaptedCopier extends DoubleAnnotatedTypeScanner<Void> {

    /** Creates a ViewpointAdaptedCopier. */
    private ViewpointAdaptedCopier() {}

    @Override
    protected Void scan(AnnotatedTypeMirror from, AnnotatedTypeMirror to) {
      if (from == null || to == null) {
        return null;
      }
      AnnotationMirrorSet replacements = new AnnotationMirrorSet();
      for (String vpa : annoToElements.keySet()) {
        AnnotationMirror anno = from.getPrimaryAnnotation(vpa);
        if (anno != null) {
          // Only replace annotations that might have been changed.
          replacements.add(anno);
        }
      }
      to.replaceAnnotations(replacements);

      if (from.getKind() != to.getKind()
          || (from.getKind() == TypeKind.TYPEVAR
              && (TypesUtils.isCapturedTypeVariable(to.getUnderlyingType())
                  || !TypesUtils.areSame(
                      (TypeVariable) from.getUnderlyingType(),
                      (TypeVariable) to.getUnderlyingType())))) {
        // If the underlying types don't match, then from has been substituted for a
        // from variable, so don't recur. The primary annotation was copied because
        // the from variable might have had a primary annotation at a use.
        // For example:
        // <T> void method(@KeyFor("a") T t) {...}
        // void use(@KeyFor("b") String s) {
        //      method(s);  // the from of the parameter should be @KeyFor("a") String
        // }
        // A type variable may also be substituted by a different type variable, in which case
        // both kinds are TYPEVAR but the bounds of `to` are unrelated to those of `from`.
        // Recurring would copy `from`'s bound annotations onto `to`'s bounds, and, if `to`'s
        // bound is itself a type variable, would corrupt that bound's own bounds.
        return null;
      }
      return super.scan(from, to);
    }

    @Override
    protected Void defaultAction(AnnotatedTypeMirror type1, AnnotatedTypeMirror type2) {
      if (type1 == null || type2 == null) {
        return null;
      }
      if (type1.getKind() != type2.getKind()) {
        throw new BugInCF("Should be the same. type: %s p: %s ", type1, type2);
      }
      return null;
    }
  }

  /**
   * Returns true if {@code atm} has any dependent type annotations. If an annotated type does not
   * have a dependent type annotation, then no standardization or viewpoint adaption is performed.
   * (This check avoids calling time-intensive methods unless required.)
   *
   * @param atm a type
   * @return true if {@code atm} has any dependent type annotations
   */
  protected boolean hasDependentType(AnnotatedTypeMirror atm) {
    if (atm == null) {
      return false;
    }
    // This is a test about the type system.
    if (!hasDependentAnnotations()) {
      return false;
    }
    // This is a test about this specific type.
    return hasDependentTypeScanner.visit(atm);
  }

  /** Returns true if the passed AnnotatedTypeMirror has any dependent type annotations. */
  @SuppressWarnings("this-escape")
  private final AnnotatedTypeScanner<Boolean, Void> hasDependentTypeScanner =
      new SimpleAnnotatedTypeScanner<>(
          (type, __) -> {
            for (AnnotationMirror annotationMirror : type.getPrimaryAnnotations()) {
              if (isExpressionAnno(annotationMirror)) {
                return true;
              }
            }
            return false;
          },
          Boolean::logicalOr,
          false);

  //
  // Methods about reassignment of a variable that a dependent type annotation names
  //

  /**
   * Returns true if a Java expression in {@code anno} might name {@code variable}, which is a local
   * variable (including a formal parameter), a field, or an array element. Returns false if {@code
   * anno} is not a dependent type annotation.
   *
   * <p>This method is conservative, except for an array element as described below: it can return
   * true for an expression that does not name {@code variable}, but it returns false only if no
   * expression in {@code anno} names {@code variable}. It examines the text of the standardized
   * expressions (see {@link #atVariableDeclaration}), in which a field is always written with a
   * receiver, as in "this.f" or "MyClass.f", and a local variable is written without one, as in "a"
   * or "a.length". A local variable might be named by an expression that contains its name without
   * a preceding period. A field {@code f} might be named by an expression that contains ".f" for
   * any receiver, because that receiver might be an alias of the object whose field is assigned. An
   * expression that contains a method call, such as "this.getArr()", might name any field, because
   * the method might read the field. An array element might be named by an expression that contains
   * an array access, because any two arrays might be aliases and any two indices might be equal,
   * except as described below. For an array element, this method is unsound: it ignores method
   * calls, even though a method might read the array element. An expression that could not be
   * parsed (see {@link DependentTypesError}) names nothing; the checker reports it separately.
   *
   * <p>If {@code path} is non-null, an expression whose text might name a field is parsed at {@code
   * path}, and it names the field only if it contains an access of the same field or a method call.
   * For example, if {@code variable} is a field named {@code length}, then "a.length" does not name
   * it if {@code a} is an array, because an array's {@code length} is a different field. Likewise,
   * a call of {@code String.length()} does not read {@code variable}, so "s.length()" does not name
   * a field if {@code s} is a local variable. An expression that cannot be parsed at {@code path}
   * might name {@code variable}.
   *
   * <p>Likewise, if {@code variable} is null and {@code path} is the path to the array access that
   * is assigned, an expression names the array element only if it contains an access of an array
   * that might be the same array, according to the types of the two arrays' elements, with an index
   * that might be the same index. For example, if {@code grid} is an {@code int[][]}, then
   * assigning {@code grid[i][j]} does not affect "grid[i]", because an {@code int} element cannot
   * be an {@code int[]}; and assigning {@code grid[0]} does not affect "grid[1]", because the two
   * indices are different integral literals.
   *
   * @param anno an annotation
   * @param variable a local variable (including a formal parameter), such as {@code a}; a field,
   *     such as {@code f}; or null for an array element, such as {@code a[0]}
   * @param path the location at which to parse the expressions in {@code anno}, or null to examine
   *     only their text; if {@code variable} is null, the path to the array access that is assigned
   * @return true if a Java expression in {@code anno} might name {@code variable}
   */
  public boolean mightName(
      AnnotationMirror anno, @Nullable VariableElement variable, @Nullable TreePath path) {
    if (!isExpressionAnno(anno)) {
      return false;
    }
    for (ExecutableElement element : getListOfExpressionElements(anno)) {
      for (String expression :
          AnnotationUtils.getElementValueArray(
              anno, element, String.class, Collections.emptyList())) {
        if (!DependentTypesError.isExpressionError(expression)
            && mightName(expression, variable, path)) {
          return true;
        }
      }
    }
    return false;
  }

  /**
   * Returns true if a Java expression in one of {@code annos} might name {@code variable}. See
   * {@link #mightName(AnnotationMirror, VariableElement, TreePath)}.
   *
   * @param annos annotations, such as those of an abstract value
   * @param variable a local variable (including a formal parameter), such as {@code a}; a field,
   *     such as {@code f}; or null for an array element, such as {@code a[0]}
   * @param path the location at which to parse the expressions in {@code annos}, or null to examine
   *     only their text; if {@code variable} is null, the path to the array access that is assigned
   * @return true if a Java expression in one of {@code annos} might name {@code variable}
   */
  public boolean mightName(
      Collection<? extends AnnotationMirror> annos,
      @Nullable VariableElement variable,
      @Nullable TreePath path) {
    for (AnnotationMirror anno : annos) {
      if (mightName(anno, variable, path)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns true if a Java expression in one of {@code annos} might name a local variable, field,
   * or array element that one of {@code nodes} assigns. A node assigns each variable that
   * evaluating it assigns, at any depth: for example, {@code a = b = c} assigns {@code a} and
   * {@code b}, {@code id(m = other)} assigns {@code m}, {@code end-- - 1} assigns {@code end}, and
   * {@code c ? (m = x) : y} assigns {@code m}. A self-assignment such as {@code m = m} does not
   * change {@code m} (see {@link #isSelfAssignment}), so it does not count as assigning {@code m},
   * though an assignment within it does. This method examines the tree of each node rather than the
   * node's operands, because the control flow graph sequences some assignments (such as those of
   * postfix increments and decrements, and those within conditional expressions) separately from
   * the operands of the node that contains them. For a node that the control flow graph uses to
   * represent the value of a postfix increment or decrement, such as the {@code n++} in {@code x ==
   * n++}, this method examines the increment or decrement. It does not account for a method call
   * that assigns a field.
   *
   * <p>A transfer function that refines the operands of a comparison, such as {@code x == (a = b)},
   * calls this method on the operands' annotations. If it returns true, an annotation might have
   * been computed before the assignment, so it would describe the old value of the variable.
   *
   * @param annos annotations, such as those of an abstract value
   * @param nodes nodes, possibly assignment nodes
   * @return true if a Java expression in one of {@code annos} might name a variable that one of
   *     {@code nodes} assigns
   */
  public boolean mightNameVariableAssignedIn(
      Collection<? extends AnnotationMirror> annos, Node... nodes) {
    if (!hasDependentAnnotations() || annos.isEmpty()) {
      return false;
    }
    return assignsVariableThat((variable, path) -> mightName(annos, variable, path), nodes);
  }

  /**
   * Returns true if {@code expression} might name a local variable, field, or array element that
   * one of {@code nodes} assigns. See {@link #mightNameVariableAssignedIn(Collection, Node...)}.
   *
   * @param expression a standardized Java expression, such as "a.length" or "this.f"
   * @param nodes nodes, possibly assignment nodes
   * @return true if {@code expression} might name a variable that one of {@code nodes} assigns
   */
  public boolean mightNameVariableAssignedIn(String expression, Node... nodes) {
    return assignsVariableThat((variable, path) -> mightName(expression, variable, path), nodes);
  }

  /**
   * Returns true if assigning {@code value} to {@code target} does not change the value of {@code
   * target}, as in {@code a = a}: the two are syntactically equal, every part of {@code target} is
   * deterministic and side-effect-free, and neither {@code targetTree} nor {@code valueTree}
   * evaluates a qualifying expression that {@code target} or {@code value} does not represent. For
   * example, {@code next().self().f = next().self().f} might assign a different object's field than
   * the one it reads, if {@code next()} is not deterministic or not side-effect-free, and {@code
   * boxes[k++].a = boxes[k++].a} assigns a different element's field than the one it reads.
   * Likewise, if {@code shared} is a static field of class {@code C}, then {@code (shared =
   * x).shared.f = (shared = y).shared.f} assigns {@code x.f}, but a {@link JavaExpression}
   * represents each side as {@code C.shared.f}, discarding the qualifying expressions (see {@link
   * #discardsQualifier}). Also, the corresponding {@code this} and {@code super} references of
   * {@code target} and {@code value} must denote the same object: in a class {@code Inner} that
   * extends its enclosing class {@code Outer}, {@code this.f = Outer.this.f} assigns the field of a
   * different object than the one it reads, but {@link JavaExpression#syntacticEquals} does not
   * distinguish {@code this} from {@code Outer.this}. Likewise, {@code Outer.this.f = f} assigns
   * the field of a different object than the one it reads, because the implicit receiver of {@code
   * f} is the current object (see {@link #sameObjectReferences}).
   *
   * <p>Neither side may contain an expression that yields a fresh object each time it is evaluated
   * (see {@link #mightYieldFreshObject}), such as {@code "" + name} in {@code pick("" + name).arr =
   * pick("" + name).arr}: a pure method {@code pick} might choose a different holder for each of
   * the two strings. Neither side may trigger the initialization of a class (see {@link
   * #mightInitializeClass}), such as by reading {@code Init.trigger} in {@code pick(which,
   * Init.trigger).arr = pick(which, Init.trigger).arr}: the initializer might change {@code which}
   * after the left-hand side has read it. That cannot happen if the two sides are the same chain of
   * names (see {@link #isSameNameChain}), as in {@code Other.arr = Other.arr}.
   *
   * <p>The caller must check that the two sides of the assignment perform the same conversions,
   * because a conversion might change the value, as in {@code end = (int) end} where {@code end} is
   * a {@code long}: a {@link JavaExpression} does not represent a conversion.
   *
   * <p>This method assumes concurrent semantics if the {@code -AconcurrentSemantics} command-line
   * option is given (see {@link #isSelfAssignment(Tree, Tree, JavaExpression, JavaExpression,
   * boolean)}).
   *
   * @param targetTree the left-hand side of an assignment
   * @param valueTree the right-hand side of the assignment
   * @param target the Java expression for {@code targetTree}
   * @param value the Java expression for {@code valueTree}
   * @return true if the assignment does not change the value of {@code target}
   */
  public boolean isSelfAssignment(
      Tree targetTree, Tree valueTree, JavaExpression target, JavaExpression value) {
    return isSelfAssignment(
        targetTree,
        valueTree,
        target,
        value,
        factory.getChecker().hasOption("concurrentSemantics"));
  }

  /**
   * Like {@link #isSelfAssignment(Tree, Tree, JavaExpression, JavaExpression)}, but under
   * concurrent semantics, also returns false if another thread might reassign a variable that
   * selects which variable {@code target} denotes: the receiver of a field access, or the array or
   * the index of an array access. Java evaluates the selectors of the left-hand side before the
   * right-hand side, so if another thread reassigns {@code k} in between, then {@code rows[k] =
   * rows[k]} might assign one element the value of another. A selector that is a local variable, as
   * {@code k} is in that assignment if {@code rows} and {@code k} are local variables, cannot be
   * reassigned by another thread.
   *
   * @param targetTree the left-hand side of an assignment
   * @param valueTree the right-hand side of the assignment
   * @param target the Java expression for {@code targetTree}
   * @param value the Java expression for {@code valueTree}
   * @param concurrentSemantics true if another thread might run between the evaluations of the two
   *     sides of the assignment
   * @return true if the assignment does not change the value of {@code target}
   */
  public boolean isSelfAssignment(
      Tree targetTree,
      Tree valueTree,
      JavaExpression target,
      JavaExpression value,
      boolean concurrentSemantics) {
    return value.syntacticEquals(target)
        && sameObjectReferences(targetTree, valueTree)
        && isPureThroughout(target)
        && !discardsQualifier(targetTree)
        && !discardsQualifier(valueTree)
        && !mightYieldFreshObject(targetTree)
        && !mightYieldFreshObject(valueTree)
        && (isSameNameChain(targetTree, valueTree) || !mightInitializeClass(targetTree, valueTree))
        && !(concurrentSemantics && selectorIsAssignableByOtherCode(target));
  }

  /**
   * Returns true if {@code assignmentTree} does not change the value of its target, as in {@code m
   * = m} or {@code values[0] = values[0]}. Unlike {@link #isSelfAssignment(Tree, Tree,
   * JavaExpression, JavaExpression)}, this method checks that the two sides perform the same
   * conversions.
   *
   * @param assignmentTree an assignment
   * @return true if the assignment does not change the value of its target
   */
  public boolean isSelfAssignment(AssignmentTree assignmentTree) {
    // A cast, as in `end = (int) end`, might change the value, and it is neither an identifier, a
    // member select, nor an array access.  JavaExpression.fromTree represents a cast within a
    // receiver or an index, as in `holders[(short) x].arr`, by an Unknown, which is syntactically
    // equal to nothing else.
    // The other overload of isSelfAssignment checks for conversions that JavaExpression.fromTree
    // does not represent, such as boxing and string conversion, which might yield a different
    // object on each evaluation.
    ExpressionTree rhs = TreeUtils.withoutParens(assignmentTree.getExpression());
    return (rhs instanceof IdentifierTree
            || rhs instanceof MemberSelectTree
            || rhs instanceof ArrayAccessTree)
        && isSelfAssignment(
            assignmentTree.getVariable(),
            rhs,
            JavaExpression.fromTree(assignmentTree.getVariable()),
            JavaExpression.fromTree(rhs));
  }

  /**
   * Returns true if other code, such as another thread, might reassign a variable in an expression
   * that selects which variable {@code target} denotes: the receiver of a field access, or the
   * array or the index of an array access. A selector that contains a method call counts: the
   * method might read mutable heap state that its receiver and arguments do not show, as a static
   * method {@code current()} might return the value of a mutable static field.
   *
   * @param target the Java expression for the left-hand side of an assignment
   * @return true if other code might reassign a variable that selects which variable {@code target}
   *     denotes
   */
  private static boolean selectorIsAssignableByOtherCode(JavaExpression target) {
    if (target instanceof FieldAccess fieldAccess) {
      return isAssignableByOtherCode(fieldAccess.getReceiver());
    } else if (target instanceof ArrayAccess arrayAccess) {
      return isAssignableByOtherCode(arrayAccess.getArray())
          || isAssignableByOtherCode(arrayAccess.getIndex());
    } else {
      return false;
    }
  }

  /**
   * Returns true if other code, such as another thread, might change the value of {@code selector}:
   * if {@link JavaExpression#isAssignableByOtherCode} returns true, or if {@code selector} contains
   * a method call, whose result might depend on mutable heap state that the method reads.
   *
   * @param selector a selector of the left-hand side of an assignment
   * @return true if other code might change the value of {@code selector}
   */
  private static boolean isAssignableByOtherCode(JavaExpression selector) {
    return selector.isAssignableByOtherCode() || selector.containsOfClass(MethodCall.class);
  }

  /**
   * Returns true if {@code targetTree} and {@code valueTree} are the same chain of names (see
   * {@link #isNameChain}): each identifier and member select of one refers to the same element as
   * the corresponding one of the other, as in {@code Other.arr} and {@code Other.arr}. Evaluating
   * such a chain initializes the class of a static member before it reads the member, and the value
   * of each name before the last static member is discarded. So, if {@code targetTree} is the
   * left-hand side of an assignment and {@code valueTree} is its right-hand side, then no class
   * initialization that evaluating either side triggers can change a value that either side reads
   * and uses. By contrast, in {@code H.shared.arr = Init.trigger.shared.arr}, where {@code shared}
   * is a static field of {@code H}, initializing {@code Init} might change {@code H.shared} after
   * the left-hand side has read it.
   *
   * @param targetTree the left-hand side of an assignment
   * @param valueTree the right-hand side of the assignment
   * @return true if {@code targetTree} and {@code valueTree} are the same chain of names
   */
  private static boolean isSameNameChain(Tree targetTree, Tree valueTree) {
    if (!(targetTree instanceof ExpressionTree target)
        || !(valueTree instanceof ExpressionTree value)) {
      return false;
    }
    target = TreeUtils.withoutParens(target);
    value = TreeUtils.withoutParens(value);
    while (target instanceof MemberSelectTree targetSelect
        && value instanceof MemberSelectTree valueSelect) {
      if (!Objects.equals(
          TreeUtils.elementFromUse(targetSelect), TreeUtils.elementFromUse(valueSelect))) {
        return false;
      }
      target = TreeUtils.withoutParens(targetSelect.getExpression());
      value = TreeUtils.withoutParens(valueSelect.getExpression());
    }
    return target instanceof IdentifierTree targetIdentifier
        && value instanceof IdentifierTree valueIdentifier
        && Objects.equals(
            TreeUtils.elementFromUse(targetIdentifier), TreeUtils.elementFromUse(valueIdentifier));
  }

  /**
   * Returns true if each object reference in {@code targetTree} denotes the same object as the
   * corresponding one in {@code valueTree}. An object reference is {@code this}, {@code super},
   * {@code Outer.this}, {@code Outer.super}, or the implicit receiver of an instance field or
   * method, as in {@code f}. The two trees must represent syntactically equal Java expressions, so
   * their object references correspond in order. The object references within the qualifying
   * expression of a static member, such as {@code Outer.this} in {@code Outer.this.table} where
   * {@code table} is static, are ignored: a {@link JavaExpression} discards that qualifying
   * expression, so counting its object references would misalign the others. For example, in a
   * class {@code Inner} that extends its enclosing class {@code Outer}, where {@code table} and
   * {@code zero} are static and {@code owner} has type {@code Outer}, the assignment {@code
   * Outer.this.table[this.k + Outer.zero].arr = Outer.table[Outer.this.k + this.owner.zero].arr}
   * reads {@code k} from different objects on its two sides.
   *
   * <p>Each object reference is represented by the class whose current or enclosing instance it
   * denotes. An implicit receiver denotes the instance of the innermost enclosing class of which
   * the field or method is a member. For example, in a class {@code Inner} that extends its
   * enclosing class {@code Outer}, which declares {@code f}, both {@code f} and {@code this.f}
   * access the field of the current object, but {@code Outer.this.f} accesses the field of the
   * enclosing object. A {@link JavaExpression} represents the receiver of each of the three by a
   * {@code ThisReference} whose type is {@code Outer}, so it cannot make this distinction.
   *
   * @param targetTree the left-hand side of an assignment
   * @param valueTree the right-hand side of the assignment
   * @return true if the corresponding object references of {@code targetTree} and {@code valueTree}
   *     denote the same object; false if they do not, or if an object reference cannot be resolved
   */
  private boolean sameObjectReferences(Tree targetTree, Tree valueTree) {
    ObjectReferenceResolver resolver = new ObjectReferenceResolver(targetTree);
    List<TypeElement> targetObjects = resolver.objectsIn(targetTree);
    if (targetObjects == null) {
      return false;
    }
    return targetObjects.equals(resolver.objectsIn(valueTree));
  }

  /**
   * Resolves the object references in the two sides of an assignment (see {@link
   * #sameObjectReferences}).
   */
  private class ObjectReferenceResolver {
    /** A tree within the assignment; its location determines the enclosing classes. */
    private final Tree location;

    /**
     * The classes that enclose {@link #location}, innermost first, or null if they have not yet
     * been computed. The list is empty if the location is not known.
     */
    private @Nullable List<TypeElement> enclosingClasses = null;

    /**
     * Creates an ObjectReferenceResolver.
     *
     * @param location a tree within the assignment
     */
    ObjectReferenceResolver(Tree location) {
      this.location = location;
    }

    /**
     * Returns the classes that enclose the assignment, innermost first.
     *
     * @return the classes that enclose the assignment, innermost first, or an empty list if they
     *     are not known
     */
    private List<TypeElement> getEnclosingClasses() {
      if (enclosingClasses == null) {
        List<TypeElement> result = new ArrayList<>();
        TreePath path = factory.getPath(location);
        TreePath classPath = path == null ? null : TreePathUtil.pathTillClass(path);
        while (classPath != null) {
          TypeElement classElement =
              TreeUtils.elementFromDeclaration((ClassTree) classPath.getLeaf());
          if (classElement != null) {
            result.add(classElement);
          }
          TreePath parent = classPath.getParentPath();
          classPath = parent == null ? null : TreePathUtil.pathTillClass(parent);
        }
        enclosingClasses = result;
      }
      return enclosingClasses;
    }

    /**
     * Returns the class of the current object at the assignment.
     *
     * @return the class of the current object at the assignment, or null if it is not known
     */
    private @Nullable TypeElement currentClass() {
      List<TypeElement> classes = getEnclosingClasses();
      return classes.isEmpty() ? null : classes.get(0);
    }

    /**
     * Returns the innermost class enclosing the assignment of which {@code member} is a member. Its
     * current or enclosing instance is the implicit receiver of {@code member}.
     *
     * @param member an instance field or method
     * @return the innermost enclosing class of which {@code member} is a member, or null if it is
     *     not known
     */
    private @Nullable TypeElement classHavingMember(Element member) {
      com.sun.tools.javac.code.Types javacTypes =
          com.sun.tools.javac.code.Types.instance(
              InternalUtils.getJavacContext(factory.getProcessingEnv()));
      for (TypeElement classElement : getEnclosingClasses()) {
        if (((Symbol) member).isMemberOf((Symbol.TypeSymbol) classElement, javacTypes)) {
          return classElement;
        }
      }
      return null;
    }

    /**
     * Returns the classes whose current or enclosing instances the object references in {@code
     * tree} denote, in the order in which the references occur.
     *
     * @param tree a side of the assignment
     * @return the classes whose instances the object references in {@code tree} denote, or null if
     *     one of them cannot be resolved
     */
    @Nullable List<TypeElement> objectsIn(Tree tree) {
      List<TypeElement> result = new ArrayList<>();
      /* Collects the classes whose instances the object references denote. */
      class ObjectReferenceScanner extends TreeScanner<Void, Void> {
        /* True if an object reference could not be resolved. */
        boolean unresolved = false;

        /* Adds classElement to the result; if it is null, records that a reference is unresolved. */
        void add(@Nullable TypeElement classElement) {
          if (classElement == null) {
            unresolved = true;
          } else {
            result.add(classElement);
          }
        }

        @Override
        public Void visitIdentifier(IdentifierTree identifierTree, Void p) {
          Name name = identifierTree.getName();
          if (name.contentEquals("this")) {
            add(TypesUtils.getTypeElement(TreeUtils.typeOf(identifierTree)));
          } else if (name.contentEquals("super")) {
            add(currentClass());
          } else {
            Element element = TreeUtils.elementFromTree(identifierTree);
            if (element != null
                && (element.getKind() == ElementKind.FIELD
                    || element.getKind() == ElementKind.METHOD)
                && !ElementUtils.isStatic(element)) {
              add(classHavingMember(element));
            }
          }
          return null;
        }

        @Override
        public Void visitMemberSelect(MemberSelectTree selectTree, Void p) {
          Name name = selectTree.getIdentifier();
          if (name.contentEquals("this")) {
            // `Outer.this`
            add(TypesUtils.getTypeElement(TreeUtils.typeOf(selectTree)));
            return null;
          } else if (name.contentEquals("super")) {
            // `Outer.super` denotes the enclosing instance of `Outer`, but `I.super`, where `I` is
            // an interface, denotes the current object.
            Element qualifier = TreeUtils.elementFromTree(selectTree.getExpression());
            if (qualifier instanceof TypeElement qualifierElement) {
              add(qualifierElement.getKind().isInterface() ? currentClass() : qualifierElement);
            } else {
              add(null);
            }
            return null;
          }
          Element member = TreeUtils.elementFromUse(selectTree);
          if (ElementUtils.isStatic(member)) {
            // A JavaExpression discards the qualifying expression of a static member, so the
            // object references in it have no corresponding position.  `discardsQualifier` checks
            // the qualifying expression for side effects.
            return null;
          }
          return super.visitMemberSelect(selectTree, p);
        }

        // The body of a class or of a lambda is not part of a Java expression that can be
        // syntactically equal to another.

        @Override
        public Void visitClass(ClassTree classTree, Void p) {
          return null;
        }

        @Override
        public Void visitLambdaExpression(LambdaExpressionTree lambdaTree, Void p) {
          return null;
        }
      }
      ObjectReferenceScanner scanner = new ObjectReferenceScanner();
      scanner.scan(tree, null);
      return scanner.unresolved ? null : result;
    }
  }

  /**
   * Returns true if {@code tree} contains an access of a static member whose qualifying expression
   * is not a chain of names (see {@link #isNameChain}), such as {@code (shared = x).shared} or
   * {@code before().pick()} where {@code shared} and {@code pick} are static. Java evaluates the
   * qualifying expression, which might have side effects, but a {@link JavaExpression} represents
   * the access by the class of the member, discarding the qualifying expression. A class literal,
   * such as {@code String[].class}, is not such an access: its qualifier is a type, which is not
   * evaluated. (Evaluating a chain of names, such as {@code Init.trigger.shared}, might initialize
   * a class; {@link #mightInitializeClass} checks for that.)
   *
   * @param tree a tree
   * @return true if {@code tree} contains an access of a static member whose qualifying expression
   *     might have side effects
   */
  private static boolean discardsQualifier(Tree tree) {
    /* Sets {@code found} if the scanned tree discards a qualifying expression. */
    class DiscardedQualifierFinder extends TreeScanner<Void, Void> {
      /* True if the scanned tree discards a qualifying expression. */
      boolean found = false;

      @Override
      public Void visitMemberSelect(MemberSelectTree selectTree, Void p) {
        if (!TreeUtils.isClassLiteral(selectTree)
            && ElementUtils.isStatic(TreeUtils.elementFromUse(selectTree))
            && !isNameChain(selectTree.getExpression())) {
          found = true;
        }
        return super.visitMemberSelect(selectTree, p);
      }
    }
    DiscardedQualifierFinder finder = new DiscardedQualifierFinder();
    finder.scan(tree, null);
    return finder.found;
  }

  /**
   * Returns true if evaluating {@code tree} might yield a fresh object, which is different from the
   * object that another evaluation of the same text yields, at a place where {@link JavaExpression}
   * does not represent the object's creation. Such a place is a string concatenation that is not a
   * compile-time constant, as in {@code "" + name}; a boxing conversion of an argument, as in
   * {@code pick(n)} where {@code n} is an {@code int} and {@code pick} takes an {@code Integer}; or
   * a call in variable-arity mode, which creates an array of its trailing arguments. A pure method
   * might choose its result by the identity of such an object. (The bodies of lambda expressions
   * and of anonymous classes are not examined: a {@link JavaExpression} for either is not
   * deterministic.)
   *
   * @param tree a tree
   * @return true if evaluating {@code tree} might yield a fresh object that a {@link
   *     JavaExpression} does not represent
   */
  private static boolean mightYieldFreshObject(Tree tree) {
    /* Sets {@code found} if the scanned tree might yield such a fresh object. */
    class FreshObjectFinder extends TreeScanner<Void, Void> {
      /* True if the scanned tree might yield such a fresh object. */
      boolean found = false;

      @Override
      public Void visitBinary(BinaryTree binaryTree, Void p) {
        if (binaryTree.getKind() == Tree.Kind.PLUS
            && TypesUtils.isString(TreeUtils.typeOf(binaryTree))
            && !TreeUtils.isCompileTimeConstant(binaryTree)) {
          found = true;
        }
        return super.visitBinary(binaryTree, p);
      }

      @Override
      public Void visitMethodInvocation(MethodInvocationTree invocationTree, Void p) {
        checkArguments(
            TreeUtils.elementFromUse(invocationTree),
            invocationTree.getArguments(),
            TreeUtils.isVarargsCall(invocationTree));
        return super.visitMethodInvocation(invocationTree, p);
      }

      @Override
      public Void visitNewClass(NewClassTree newClassTree, Void p) {
        checkArguments(
            TreeUtils.elementFromUse(newClassTree),
            newClassTree.getArguments(),
            TreeUtils.isVarargsCall(newClassTree));
        scan(newClassTree.getEnclosingExpression(), p);
        scan(newClassTree.getArguments(), p);
        return null;
      }

      /*
       * Sets {@code found} if a call of {@code method} with {@code arguments} creates an array of
       * trailing arguments or boxes an argument.
       *
       * @param method the invoked method or constructor
       * @param arguments the arguments of the call
       * @param isVarargsCall true if the call is in variable-arity mode
       */
      void checkArguments(
          ExecutableElement method,
          List<? extends ExpressionTree> arguments,
          boolean isVarargsCall) {
        if (isVarargsCall) {
          found = true;
          return;
        }
        List<? extends VariableElement> parameters = method.getParameters();
        for (int i = 0; i < arguments.size() && i < parameters.size(); i++) {
          if (TreeUtils.typeOf(arguments.get(i)).getKind().isPrimitive()
              && !parameters.get(i).asType().getKind().isPrimitive()) {
            found = true;
          }
        }
      }

      @Override
      public Void visitLambdaExpression(LambdaExpressionTree lambdaTree, Void p) {
        return null;
      }

      @Override
      public Void visitClass(ClassTree classTree, Void p) {
        return null;
      }
    }
    FreshObjectFinder finder = new FreshObjectFinder();
    finder.scan(tree, null);
    return finder.found;
  }

  /**
   * Returns true if evaluating {@code targetTree} or {@code valueTree} might initialize a class: if
   * either one reads a static field that is not a compile-time constant, or calls a static method,
   * of a class that might not yet be initialized. The class initializer might have side effects:
   * for example, in {@code H.shared.arr = Init.trigger.shared.arr}, where {@code shared} is a
   * static field of {@code H}, initializing {@code Init} might change {@code H.shared} after the
   * left-hand side has read it. A class is known to be initialized if it is the innermost class
   * that encloses the assignment or one of its superclasses, because a class and its superclasses
   * are initialized before any of the class's code runs. A JDK class (in a package whose name
   * starts with "java.") is assumed not to change a variable of the program when it is initialized.
   * A class literal, such as {@code Init.class}, does not initialize its class.
   *
   * @param targetTree the left-hand side of an assignment
   * @param valueTree the right-hand side of the assignment
   * @return true if evaluating {@code targetTree} or {@code valueTree} might initialize a class
   */
  private boolean mightInitializeClass(Tree targetTree, Tree valueTree) {
    /* Sets {@code found} if the scanned tree might initialize a class. */
    class ClassInitializationFinder extends TreeScanner<Void, Void> {
      /* True if the scanned tree might initialize a class. */
      boolean found = false;

      /* The classes that are known to be initialized, or null if not yet computed. */
      @Nullable List<TypeElement> initialized = null;

      @Override
      public Void visitIdentifier(IdentifierTree identifierTree, Void p) {
        check(TreeUtils.elementFromTree(identifierTree));
        return null;
      }

      @Override
      public Void visitMemberSelect(MemberSelectTree selectTree, Void p) {
        if (TreeUtils.isClassLiteral(selectTree)) {
          return null;
        }
        check(TreeUtils.elementFromUse(selectTree));
        return super.visitMemberSelect(selectTree, p);
      }

      @Override
      public Void visitAnnotation(AnnotationTree annotationTree, Void p) {
        // An annotation, as in the type of a cast, is not evaluated.
        return null;
      }

      /*
       * Sets {@code found} if {@code element} is a static field that is not a compile-time constant
       * or a static method, and its class might not be initialized.
       *
       * @param element the element that an identifier or a member select refers to
       */
      void check(@Nullable Element element) {
        if (element == null
            || !ElementUtils.isStatic(element)
            || !(element.getKind().isField() || element.getKind() == ElementKind.METHOD)
            || ElementUtils.isCompileTimeConstant(element)) {
          return;
        }
        TypeElement declaringClass = ElementUtils.enclosingTypeElement(element);
        if (declaringClass == null) {
          found = true;
          return;
        }
        if (declaringClass.getQualifiedName().toString().startsWith("java.")) {
          return;
        }
        if (!getInitialized().contains(declaringClass)) {
          found = true;
        }
      }

      /*
       * Returns the classes that are known to be initialized:  the innermost class that encloses
       * the assignment, and its superclasses.
       *
       * @return the classes that are known to be initialized
       */
      List<TypeElement> getInitialized() {
        List<TypeElement> result = initialized;
        if (result == null) {
          result = new ArrayList<>();
          TreePath path = factory.getPath(targetTree);
          ClassTree classTree = path == null ? null : TreePathUtil.enclosingClass(path);
          TypeElement classElement =
              classTree == null ? null : TreeUtils.elementFromDeclaration(classTree);
          while (classElement != null) {
            result.add(classElement);
            classElement = ElementUtils.getSuperClass(classElement);
          }
          initialized = result;
        }
        return result;
      }

      @Override
      public Void visitLambdaExpression(LambdaExpressionTree lambdaTree, Void p) {
        return null;
      }

      @Override
      public Void visitClass(ClassTree classTree, Void p) {
        return null;
      }
    }
    ClassInitializationFinder finder = new ClassInitializationFinder();
    finder.scan(targetTree, null);
    finder.scan(valueTree, null);
    return finder.found;
  }

  /**
   * Returns true if {@code tree} is an identifier, or a member select whose qualifying expression
   * is such a tree, such as {@code a}, {@code this}, {@code a.b.c}, or {@code java.util.List}.
   * Evaluating such a tree has no side effects.
   *
   * @param tree an expression tree
   * @return true if {@code tree} is a chain of names
   */
  private static boolean isNameChain(ExpressionTree tree) {
    tree = TreeUtils.withoutParens(tree);
    while (tree instanceof MemberSelectTree selectTree) {
      tree = TreeUtils.withoutParens(selectTree.getExpression());
    }
    return tree instanceof IdentifierTree;
  }

  /**
   * Returns true if {@code expression} and each of its subexpressions are deterministic and
   * side-effect-free. This differs from {@link JavaExpression#isDeterministic}, because {@link
   * MethodCall#isDeterministic} does not examine the receiver of the call, and {@link
   * UnaryOperation#isDeterministic} does not account for an increment or decrement, such as {@code
   * k++}, which yields a different value each time it is evaluated. Also, a deterministic method
   * might have side effects, which can change the result of its next call. Finally, an array
   * creation yields a fresh array each time it is evaluated, though {@link
   * ArrayCreation#isDeterministic} might return true: for example, in {@code pick(new
   * Object[0]).arr = pick(new Object[0]).arr}, a pure method {@code pick} might choose a different
   * object for each of the two arrays, such as by their identity hash codes.
   *
   * @param expression a Java expression
   * @return true if {@code expression} and each of its subexpressions are deterministic and
   *     side-effect-free, and {@code expression} contains no array creation
   */
  public boolean isPureThroughout(JavaExpression expression) {
    if (!expression.isDeterministic(factory)) {
      return false;
    }
    /*
     * Sets {@code impure} if the scanned expression contains a method call that is not both
     * deterministic and side-effect-free, or an increment or decrement.
     */
    class ImpurityFinder extends JavaExpressionScanner<Void> {
      /*
       * True if the scanned expression contains a method call that is not both deterministic and
       * side-effect-free, or an increment or decrement.
       */
      boolean impure = false;

      @Override
      protected Void visitMethodCall(MethodCall methodCallExpr, Void p) {
        if (!methodCallExpr.isDeterministic(factory)
            || !factory.isSideEffectFree(methodCallExpr.getElement())) {
          impure = true;
        }
        return super.visitMethodCall(methodCallExpr, p);
      }

      @Override
      protected Void visitUnaryOperation(UnaryOperation unaryOpExpr, Void p) {
        switch (unaryOpExpr.getOperationKind()) {
          case PREFIX_INCREMENT, PREFIX_DECREMENT, POSTFIX_INCREMENT, POSTFIX_DECREMENT ->
              impure = true;
          default -> {}
        }
        return super.visitUnaryOperation(unaryOpExpr, p);
      }

      @Override
      protected Void visitArrayCreation(ArrayCreation arrayCreationExpr, Void p) {
        impure = true;
        return super.visitArrayCreation(arrayCreationExpr, p);
      }
    }
    ImpurityFinder finder = new ImpurityFinder();
    finder.scan(expression, null);
    return !finder.impure;
  }

  /**
   * Returns true if one of {@code nodes} assigns a local variable, field, or array element for
   * which {@code test} is true. See {@link #mightNameVariableAssignedIn(Collection, Node...)}. For
   * example, a transfer function can pass {@code value::mightName} as {@code test} to determine
   * whether an abstract value, including facts that are not in its annotations, might name an
   * assigned variable (see {@link org.checkerframework.framework.flow.CFAbstractValue#mightName}).
   *
   * @param test a test of an assigned variable (null for an array element) and the location of the
   *     assignment (or null if it is not known)
   * @param nodes nodes, possibly assignment nodes
   * @return true if one of {@code nodes} assigns a variable for which {@code test} is true
   */
  public boolean assignsVariableThat(
      BiPredicate<@Nullable VariableElement, @Nullable TreePath> test, Node... nodes) {
    for (Node node : nodes) {
      Tree tree = sourceTree(node);
      if (tree != null && assignsVariableThat(test, tree, false)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns the tree of the source code that {@code node} represents. That is usually the tree of
   * {@code node}. But the control flow graph represents the value of some expressions, such as the
   * postfix increment {@code n++}, by a use of a synthetic local variable whose initializer is (a
   * part of) the expression. For such a node, this method returns the expression: for example, the
   * postfix increment rather than the use of the synthetic variable. That is so even if the use of
   * the synthetic variable is unboxed, as in {@code n++} where {@code n} is an {@code Integer}.
   *
   * @param node a node
   * @return the tree of the source code that {@code node} represents, or null if none
   */
  public @Nullable Tree sourceTree(Node node) {
    Tree tree = node.getTree();
    // The control flow graph unboxes a value by a synthetic call such as `tmp.intValue()`.  If its
    // receiver is a synthetic variable, examine the variable.
    if (tree instanceof MethodInvocationTree invocation
        && invocation.getArguments().isEmpty()
        && invocation.getMethodSelect() instanceof MemberSelectTree select
        && select.getExpression() instanceof IdentifierTree receiver
        && TreeUtils.elementFromUse(receiver) instanceof DetachedVarSymbol) {
      tree = receiver;
    }
    if (!(tree instanceof IdentifierTree identifierTree)
        || !(TreeUtils.elementFromUse(identifierTree) instanceof DetachedVarSymbol sym)) {
      return tree;
    }
    VariableTree declaration = sym.getDeclaration();
    ExpressionTree initializer = declaration == null ? null : declaration.getInitializer();
    if (initializer == null) {
      return tree;
    }
    // The initializer of the synthetic variable for a postfix increment or decrement is its
    // operand; the increment or decrement is the operand's parent.
    TreePath initializerPath = factory.getPath(initializer);
    if (initializerPath != null
        && initializerPath.getParentPath() != null
        && initializerPath.getParentPath().getLeaf() instanceof UnaryTree unaryTree) {
      return unaryTree;
    }
    return initializer;
  }

  /**
   * Returns true if evaluating {@code tree} assigns a local variable, field, or array element for
   * which {@code test} is true, via an assignment, a compound assignment, or an increment or
   * decrement. The bodies of lambda expressions within {@code tree} are not evaluated, so they are
   * ignored unless {@code includeLambdaBodies} is true. Within the body of a lambda expression, an
   * assignment of a local variable is ignored, because the variable is declared within the body. Of
   * the body of an anonymous class within {@code tree}, only the initializer blocks and the field
   * initializers (instance and static) are examined: they might be evaluated when the class is
   * instantiated, but its methods are not. A class declaration that is not the body of a {@code
   * new} expression, such as a local class declared in an initializer block, is ignored. Within the
   * body of an anonymous class, an assignment of a local variable is ignored, because the variable
   * is declared within the body, and the location that is passed to {@code test} for an assignment
   * of a field is that of the outermost {@code new} expression rather than that of the assignment,
   * because an expression such as "this.f" has a different meaning within the body.
   *
   * @param test a test of an assigned variable (null for an array element) and the location of the
   *     assignment (or null if it is not known)
   * @param tree a tree
   * @param includeLambdaBodies true if the bodies of lambda expressions within {@code tree} are
   *     examined, as when {@code tree} is the body of a method and the caller needs every
   *     assignment that might run while the method's code, or a lambda expression that it creates,
   *     runs
   * @return true if evaluating {@code tree} assigns a variable for which {@code test} is true
   */
  public boolean assignsVariableThat(
      BiPredicate<@Nullable VariableElement, @Nullable TreePath> test,
      Tree tree,
      boolean includeLambdaBodies) {
    /* Sets {@code found} if the scanned tree assigns a variable for which {@code test} is true. */
    class AssignmentFinder extends TreeScanner<Void, Void> {
      /* True if the scanned tree assigns a variable for which {@code test} is true. */
      boolean found = false;

      /* The number of class bodies within {@code tree} that enclose the scanned tree. */
      int classDepth = 0;

      /* The number of lambda bodies within {@code tree} that enclose the scanned tree. */
      int lambdaDepth = 0;

      /*
       * The outermost {@code new} expression with a class body within {@code tree} that encloses
       * the scanned tree, or null if {@link #classDepth} is 0.
       */
      @Nullable NewClassTree outermostNewClass = null;

      /*
       * Sets {@code found} if {@code test} is true of the variable that {@code target} is.
       *
       * @param target the target of an assignment, compound assignment, increment, or decrement
       */
      void checkTarget(ExpressionTree target) {
        ExpressionTree variableTree = TreeUtils.withoutParens(target);
        if (variableTree instanceof ArrayAccessTree) {
          if (test.test(null, factory.getPath(variableTree))) {
            found = true;
          }
          return;
        }
        if (!(variableTree instanceof IdentifierTree || variableTree instanceof MemberSelectTree)) {
          return;
        }
        Element element = TreeUtils.elementFromUse(variableTree);
        if ((classDepth > 0 || lambdaDepth > 0)
            && element != null
            && !element.getKind().isField()) {
          // A local variable that code within a class body or a lambda body assigns is declared in
          // that body:  a local variable of an enclosing method that the body uses must be
          // effectively final.  So the assignment does not change a variable of the code around
          // `tree`, even if it has the same name as one.
          return;
        }
        // Within a class body, an expression such as "this.f" has a different meaning than in the
        // code around the class body, where the expression was written.  So parse the expression
        // where the outermost class body is created.
        Tree location = outermostNewClass == null ? variableTree : outermostNewClass;
        TreePath path = factory.getPath(location);
        if (element instanceof VariableElement variable && test.test(variable, path)) {
          found = true;
        }
      }

      @Override
      public Void visitAssignment(AssignmentTree assignmentTree, Void p) {
        if (!isSelfAssignment(assignmentTree)) {
          checkTarget(assignmentTree.getVariable());
        }
        return super.visitAssignment(assignmentTree, p);
      }

      @Override
      public Void visitCompoundAssignment(CompoundAssignmentTree assignmentTree, Void p) {
        checkTarget(assignmentTree.getVariable());
        return super.visitCompoundAssignment(assignmentTree, p);
      }

      @Override
      public Void visitUnary(UnaryTree unaryTree, Void p) {
        switch (unaryTree.getKind()) {
          case PREFIX_INCREMENT, PREFIX_DECREMENT, POSTFIX_INCREMENT, POSTFIX_DECREMENT ->
              checkTarget(unaryTree.getExpression());
          default -> {}
        }
        return super.visitUnary(unaryTree, p);
      }

      @Override
      public Void visitLambdaExpression(LambdaExpressionTree lambdaTree, Void p) {
        if (includeLambdaBodies) {
          // A lambda expression does not change the meaning of "this", so an expression such as
          // "this.f" has the same meaning within its body as around it.
          lambdaDepth++;
          try {
            scan(lambdaTree.getBody(), p);
          } finally {
            lambdaDepth--;
          }
        }
        return null;
      }

      @Override
      public Void visitAnnotation(AnnotationTree annotationTree, Void p) {
        // An annotation, as in the type of a cast `(int @MinLen(value = ONE) []) b`, is not
        // evaluated.  An argument such as `value = ONE` is an AssignmentTree, but it assigns an
        // annotation element, not a variable.  The operand of a cast is still scanned.
        return null;
      }

      @Override
      public Void visitNewClass(NewClassTree newClassTree, Void p) {
        // The identifier and type arguments contain no assignments.
        scan(newClassTree.getEnclosingExpression(), p);
        scan(newClassTree.getArguments(), p);
        ClassTree classBody = newClassTree.getClassBody();
        if (classBody != null) {
          // The initializers of an anonymous class run when its `new` expression is evaluated:
          // the instance initializers each time, and the static initializers (permitted since
          // Java 16) the first time.  Its methods do not run.
          if (classDepth == 0) {
            outermostNewClass = newClassTree;
          }
          classDepth++;
          try {
            scanInitializers(classBody, p);
          } finally {
            classDepth--;
            if (classDepth == 0) {
              outermostNewClass = null;
            }
          }
        }
        return null;
      }

      @Override
      public Void visitClass(ClassTree classTree, Void p) {
        // A class declaration that is not the body of a `new` expression is only declared, so
        // none of its code runs.
        return null;
      }

      /*
       * Scans the initializer blocks and the field initializers, both instance and static, of
       * {@code classTree}.
       *
       * @param classTree a class body
       * @param p unused
       */
      void scanInitializers(ClassTree classTree, Void p) {
        for (Tree member : classTree.getMembers()) {
          if (member instanceof BlockTree block) {
            scan(block, p);
          } else if (member instanceof VariableTree variableTree) {
            scan(variableTree.getInitializer(), p);
          }
        }
      }
    }
    AssignmentFinder finder = new AssignmentFinder();
    finder.scan(tree, null);
    return finder.found;
  }

  /**
   * Returns true if {@code expression} might name {@code variable}. See {@link
   * #mightName(AnnotationMirror, VariableElement, TreePath)}.
   *
   * @param expression a standardized Java expression, such as "a.length" or "this.f"
   * @param variable a local variable (including a formal parameter), such as {@code a}; a field,
   *     such as {@code f}; or null for an array element, such as {@code a[0]}
   * @param path the location at which to parse {@code expression}, or null to examine only its
   *     text; if {@code variable} is null, the path to the array access that is assigned
   * @return true if {@code expression} might name {@code variable}
   */
  public boolean mightName(
      String expression, @Nullable VariableElement variable, @Nullable TreePath path) {
    // The contents of a literal, as in `lookup("n")`, name no variable.
    String code = withoutLiteralContents(expression);
    if (variable == null) {
      // A method call might read an array element, as in "this.getArr()" where getArr() returns
      // this.arrs[0], but this method ignores method calls. A refined type often contains a method
      // call, as in @SameLen("s.toString()"), and a loop that fills an array assigns an array
      // element on each iteration, so treating a method call as naming every array element would
      // discard too many refined types.
      return code.indexOf('[') != -1
          && (path == null || mightContainAccessOfElement(expression, path));
    }
    boolean textMightName = textMightName(code, variable);
    if (!variable.getKind().isField()) {
      return textMightName;
    }
    // A method call might read the field, as in "this.getArr()" where getArr() returns this.arr.
    // This is consistent with CFAbstractStore, which discards its values for all method calls when
    // a field is assigned.
    if (!textMightName && !mightContainMethodCall(code)) {
      return false;
    }
    return path == null || mightContainAccessOf(expression, variable, path);
  }

  /**
   * Returns true if {@code code} contains text that might name {@code variable}. For a field, that
   * is a period followed by the field's name. For a local variable, that is its name, not preceded
   * by an identifier character or a period (which would make it a field or a part of a qualified
   * name), and not the start of a qualified type name (see {@link #isQualifiedTypeName}). In either
   * case, the name must not be followed by an identifier character or "(" (a method call).
   *
   * @param code a standardized Java expression, without the contents of its literals (see {@link
   *     #withoutLiteralContents})
   * @param variable a local variable (including a formal parameter) or a field
   * @return true if {@code code} contains text that might name {@code variable}
   */
  private boolean textMightName(String code, VariableElement variable) {
    Matcher matcher = namePattern(variable).matcher(code);
    if (variable.getKind().isField()) {
      return matcher.find();
    }
    while (matcher.find()) {
      int start = matcher.start();
      if (start != 0) {
        // Examine the whole code point, which might be a surrogate pair, rather than a char.
        int previous = code.codePointBefore(start);
        if (previous == '.' || Character.isJavaIdentifierPart(previous)) {
          continue;
        }
      }
      if (!isQualifiedTypeName(code, start, matcher.end(), variable)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns true if the text of {@code code} that starts at {@code start}, where the name of the
   * local variable {@code variable} appears, is the start of a qualified type name rather than a
   * use of {@code variable}. For example, a standardized expression prints an access of the static
   * field {@code MAP} of class {@code pkg.SomeClass} as "pkg.SomeClass.MAP", even if a local
   * variable named {@code pkg} is in scope. That is the case if the name is followed by a sequence
   * of "." and identifiers that, with the name, is the canonical name of a type, and the type of
   * {@code variable} has no field with the name of the first of those identifiers (so the text
   * cannot be an access of a field of {@code variable}). A prefix that is followed by "(" is not a
   * type name, because it might be a call of a method of {@code variable}.
   *
   * @param code a standardized Java expression, without the contents of its literals
   * @param start the index in {@code code} at which the name of {@code variable} starts
   * @param end the index in {@code code} at which the name of {@code variable} ends
   * @param variable a local variable
   * @return true if the text at {@code start} is a qualified type name, not a use of {@code
   *     variable}
   */
  private boolean isQualifiedTypeName(String code, int start, int end, VariableElement variable) {
    if (end >= code.length() || code.charAt(end) != '.') {
      return false;
    }
    Elements elements = factory.getElementUtils();
    String firstMember = null;
    int i = end;
    while (i < code.length() && code.charAt(i) == '.') {
      int identifierStart = i + 1;
      int identifierEnd = identifierStart;
      while (identifierEnd < code.length()) {
        int codePoint = code.codePointAt(identifierEnd);
        if (!Character.isJavaIdentifierPart(codePoint)) {
          break;
        }
        identifierEnd += Character.charCount(codePoint);
      }
      if (identifierEnd == identifierStart) {
        return false;
      }
      if (firstMember == null) {
        firstMember = code.substring(identifierStart, identifierEnd);
        if (mightHaveField(variable.asType(), firstMember)) {
          return false;
        }
      }
      // A name followed by "(" is a method call, as `p.select()` might be a call of an instance
      // method of the local variable `p`, even if a type `p.select` exists.
      if (identifierEnd < code.length() && code.charAt(identifierEnd) == '(') {
        return false;
      }
      @SuppressWarnings("signature:assignment") // identifiers separated by "."
      @FullyQualifiedName String qualifiedName = code.substring(start, identifierEnd);
      if (elements.getTypeElement(qualifiedName) != null) {
        return true;
      }
      i = identifierEnd;
    }
    return false;
  }

  /**
   * Returns true if a value of type {@code type} might have a field named {@code name}.
   *
   * @param type a type
   * @param name the name of a field
   * @return true if a value of type {@code type} might have a field named {@code name}
   */
  private boolean mightHaveField(TypeMirror type, String name) {
    if (type.getKind().isPrimitive()) {
      return false;
    }
    if (type.getKind() == TypeKind.ARRAY) {
      return name.equals("length");
    }
    if (type.getKind() != TypeKind.DECLARED) {
      return true;
    }
    TypeElement typeElement = (TypeElement) ((DeclaredType) type).asElement();
    for (Element member : factory.getElementUtils().getAllMembers(typeElement)) {
      if (member.getKind().isField() && member.getSimpleName().contentEquals(name)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns {@code expression}, with each character within a string or character literal replaced
   * by a space. The quotation marks remain, and the result has the same length as {@code
   * expression}.
   *
   * @param expression a Java expression
   * @return {@code expression}, with the contents of its literals replaced by spaces
   */
  public static String withoutLiteralContents(String expression) {
    if (expression.indexOf('"') == -1 && expression.indexOf('\'') == -1) {
      return expression;
    }
    StringBuilder result = new StringBuilder(expression.length());
    // The quotation mark that ends the current literal, or 0 if not within a literal.
    char closingQuote = 0;
    boolean escaped = false;
    for (int i = 0; i < expression.length(); i++) {
      char c = expression.charAt(i);
      if (closingQuote == 0) {
        if (c == '"' || c == '\'') {
          closingQuote = c;
        }
        result.append(c);
      } else if (escaped) {
        escaped = false;
        result.append(' ');
      } else if (c == '\\') {
        escaped = true;
        result.append(' ');
      } else if (c == closingQuote) {
        closingQuote = 0;
        result.append(c);
      } else {
        result.append(' ');
      }
    }
    return result.toString();
  }

  /**
   * Returns true if {@code expression} contains text that might be a method call (or an object
   * creation): an identifier or a type argument list, followed by "(".
   *
   * @param expression a standardized Java expression
   * @return true if {@code expression} might contain a method call
   */
  private static boolean mightContainMethodCall(String expression) {
    for (int i = expression.indexOf('(', 1); i != -1; i = expression.indexOf('(', i + 1)) {
      int previous = expression.codePointBefore(i);
      if (previous == '>' || Character.isJavaIdentifierPart(previous)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns true if {@code expression}, parsed at {@code path}, might contain an access of {@code
   * field} with any receiver: that is, if it contains such an access or a method call other than
   * {@code String.length()} (which might read {@code field}), or if it cannot be parsed at {@code
   * path}. An access of a field with the same name as {@code field} whose receiver is {@code this}
   * or {@code super}, or is rooted at one of them (see {@link #isRootedAtThisOrSuper}), counts as
   * an access of {@code field}: a standardized expression prints {@code Outer.this.f} as "this.f",
   * which in a class that declares its own field {@code f} parses as an access of that field, and
   * it prints {@code Outer.this.h.f} as "this.h.f", which in a class that declares its own field
   * {@code h} parses as an access of the field {@code f} of a different class. That can happen only
   * in a class that has an enclosing instance (see {@link #hasEnclosingInstance}). Likewise, an
   * access of a field with the same name as {@code field} whose receiver is rooted at a local
   * variable (see {@link #isRootedAtLocalVariable}) counts: at {@code path}, the local variable's
   * name might denote something else than where the expression was written. An array's {@code
   * length} does not count, unless that local variable might not be the one that the expression
   * named where it was written (see {@link #mightDenoteSomethingElse}). Otherwise, only an access
   * of {@code field} itself counts. In a class that has an enclosing instance, a call of {@code
   * String.length()} whose receiver is rooted at {@code this} or {@code super} counts as a method
   * call that might read {@code field}, as does a call of {@code String.length()} whose receiver is
   * rooted at a local variable that might not be the one that the expression named where it was
   * written (see {@link #mightDenoteSomethingElse}).
   *
   * @param expression a standardized Java expression, such as "a.length" or "this.f"
   * @param field a field
   * @param path the location at which to parse {@code expression}
   * @return true if {@code expression} might contain an access of {@code field}
   */
  private boolean mightContainAccessOf(String expression, VariableElement field, TreePath path) {
    JavaExpression javaExpr;
    try {
      javaExpr = StringToJavaExpression.atPath(expression, path, factory.getChecker());
    } catch (JavaExpressionParseException e) {
      return true;
    }
    // Only in a class that has an enclosing instance might "this" have been printed for
    // `Outer.this`.
    boolean mightHideEnclosingFields = hasEnclosingInstance(path);
    /*
     * Sets {@code found} if the scanned expression contains an access of {@code field} or a method
     * call.
     */
    class FieldAccessFinder extends JavaExpressionScanner<Void> {
      /* True if the scanned expression contains an access of {@code field} or a method call. */
      boolean found = false;

      @Override
      protected Void visitFieldAccess(FieldAccess fieldAccessExpr, Void p) {
        VariableElement accessed = fieldAccessExpr.getField();
        // A standardized expression prints both `this` and `Outer.this` as "this", so "this.f"
        // might have been `Outer.this.f`, even if it parses as an access of a field `f` that the
        // current class declares.  Treat it as an access of each field named `f`.  Likewise for
        // `super` and `Outer.super`, and for a receiver that is rooted at one of them, as in
        // "this.h.f":  if `h` is a field of `Outer` that a field `h` of the current class hides,
        // then "this.h.f" parses as an access of a different field `f`.
        // Similarly, a local variable at `path` might not be the one that the expression named
        // where it was written:  a later block might declare a different local variable with the
        // same name and a different type, so "h.f" parses as an access of a different field `f`.
        // An array's `length`, however, is not a field that an assignment can change, unless the
        // receiver's root local variable might have been a different variable where the
        // expression was written:  "h.length" might have been written where `h` was a variable
        // whose class has a field `length`, and a later block might declare an `int[] h`.
        JavaExpression receiver = fieldAccessExpr.getReceiver();
        boolean sameName = accessed.getSimpleName().contentEquals(field.getSimpleName());
        LocalVariable rootLocal = rootLocalVariable(receiver);
        if (accessed.equals(field)
            || (sameName && mightHideEnclosingFields && isRootedAtThisOrSuper(receiver))
            || (sameName
                && isRootedAtLocalVariable(receiver)
                && !(receiver.getType().getKind() == TypeKind.ARRAY
                    && accessed.getSimpleName().contentEquals("length")
                    && rootLocal != null
                    && !mightDenoteSomethingElse(rootLocal, path)))) {
          found = true;
        }
        return super.visitFieldAccess(fieldAccessExpr, p);
      }

      @Override
      protected Void visitMethodCall(MethodCall methodCallExpr, Void p) {
        // String.length() reads only the string's own state, never `field`.  Its receiver might
        // still access `field`, so scan it.  But a call whose receiver is rooted at "this" or
        // "super" might be a different call:  "this.s.length()" might have been
        // `Outer.this.s.length()`, which in a class that declares its own field `s` of type
        // `String` parses as a call of `String.length()`, but which might call a method `length()`
        // of the class of `Outer.this.s` that reads `field`.  Likewise, a call whose receiver is
        // rooted at a local variable might be a different call:  "h.length()" might have been
        // written where `h` denoted a variable whose class has a method `length()` that reads
        // `field`, and a later block might declare a `String h`.
        JavaExpression receiver = methodCallExpr.getReceiver();
        LocalVariable rootLocal = rootLocalVariable(receiver);
        if (!methodCallExpr.isStringLength()
            || (mightHideEnclosingFields && isRootedAtThisOrSuper(receiver))
            || (rootLocal != null && mightDenoteSomethingElse(rootLocal, path))) {
          found = true;
        }
        return super.visitMethodCall(methodCallExpr, p);
      }
    }
    FieldAccessFinder finder = new FieldAccessFinder();
    finder.scan(javaExpr, null);
    return finder.found;
  }

  /**
   * Returns true if {@code expression}, parsed at {@code elementPath}, might contain an access of
   * the array element that {@code elementPath} denotes: that is, if it contains an array access
   * that might denote the same element (see {@link #mightBeSameElement}), or if the types of its
   * array accesses are not known. The types are not known if {@code expression} cannot be parsed at
   * {@code elementPath}, or if a name in it might denote a different variable there than where the
   * expression was written:
   *
   * <ul>
   *   <li>{@code this} or {@code super}, in a class that has an enclosing instance (see {@link
   *       #hasEnclosingInstance}), because a standardized expression prints {@code Outer.this} as
   *       "this". But in a field access such as "this.f", it is unambiguous if no enclosing class
   *       has a field named {@code f} (see {@link #enclosingClassHasField}).
   *   <li>A local variable, if a class has the same name, or if another local variable has the same
   *       name and a different type (see {@link #mightDenoteSomethingElse(LocalVariable, TreePath,
   *       Predicate)}).
   *   <li>The name of a local variable that is not in scope at {@code elementPath}, which parses as
   *       a field access. The text of the parsed expression differs from {@code expression},
   *       because the former writes the field's receiver.
   * </ul>
   *
   * This method ignores method calls, even though a method might read the array element.
   *
   * @param expression a standardized Java expression, such as "arrs[0].length"
   * @param elementPath the path to an array access that is the target of an assignment
   * @return true if {@code expression} might contain an access of the array element that {@code
   *     elementPath} denotes
   */
  private boolean mightContainAccessOfElement(String expression, TreePath elementPath) {
    if (!(elementPath.getLeaf() instanceof ArrayAccessTree elementTree)) {
      return true;
    }
    JavaExpression javaExpr;
    try {
      javaExpr = StringToJavaExpression.atPath(expression, elementPath, factory.getChecker());
    } catch (JavaExpressionParseException e) {
      return true;
    }
    if (!javaExpr.toString().equals(expression)) {
      return true;
    }
    ArrayAccess element = (ArrayAccess) JavaExpression.fromTree(elementTree);
    boolean mightHideEnclosingFields = hasEnclosingInstance(elementPath);
    /* Sets {@code found} if the scanned expression might contain an access of the element. */
    class ElementAccessFinder extends JavaExpressionScanner<Void> {
      /* True if the scanned expression might contain an access of the element. */
      boolean found = false;

      @Override
      protected Void visitArrayAccess(ArrayAccess arrayAccessExpr, Void p) {
        if (mightBeSameElement(arrayAccessExpr, element)) {
          found = true;
        }
        return super.visitArrayAccess(arrayAccessExpr, p);
      }

      @Override
      protected Void visitLocalVariable(LocalVariable localVarExpr, Void p) {
        // Another variable of the same type does not matter, because only the types of the array
        // accesses and their literal indices matter.  For example, a method might contain two loops
        // that declare `int i`.
        TypeMirror localType = localVarExpr.getElement().asType();
        if (mightDenoteSomethingElse(
            localVarExpr, elementPath, type -> !factory.types.isSameType(type, localType))) {
          found = true;
        }
        return super.visitLocalVariable(localVarExpr, p);
      }

      @Override
      protected Void visitFieldAccess(FieldAccess fieldAccessExpr, Void p) {
        JavaExpression receiver = fieldAccessExpr.getReceiver();
        if ((receiver instanceof ThisReference || receiver instanceof SuperReference)
            && !enclosingClassHasField(elementPath, fieldAccessExpr.getField().getSimpleName())) {
          // Do not visit the receiver, which is unambiguous.
          return null;
        }
        return super.visitFieldAccess(fieldAccessExpr, p);
      }

      @Override
      protected Void visitThisReference(ThisReference thisExpr, Void p) {
        if (mightHideEnclosingFields) {
          found = true;
        }
        return super.visitThisReference(thisExpr, p);
      }

      @Override
      protected Void visitSuperReference(SuperReference superExpr, Void p) {
        if (mightHideEnclosingFields) {
          found = true;
        }
        return super.visitSuperReference(superExpr, p);
      }

      @Override
      protected Void visitUnknown(Unknown unknownExpr, Void p) {
        found = true;
        return super.visitUnknown(unknownExpr, p);
      }
    }
    ElementAccessFinder finder = new ElementAccessFinder();
    finder.scan(javaExpr, null);
    return finder.found;
  }

  /**
   * Returns true if the innermost class that encloses {@code path} might have an enclosing
   * instance. Only within such a class can an expression contain {@code Outer.this}, which a
   * standardized expression prints as "this". A top-level class and a static member class have no
   * enclosing instance.
   *
   * @param path a location
   * @return true if the innermost class that encloses {@code path} might have an enclosing instance
   */
  private static boolean hasEnclosingInstance(TreePath path) {
    ClassTree classTree = TreePathUtil.enclosingClass(path);
    TypeElement classElement =
        classTree == null ? null : TreeUtils.elementFromDeclaration(classTree);
    if (classElement == null) {
      return true;
    }
    return switch (classElement.getNestingKind()) {
      case TOP_LEVEL -> false;
      case MEMBER -> !ElementUtils.isStatic(classElement);
      default -> true;
    };
  }

  /**
   * Returns true if a class that encloses the innermost class that encloses {@code path} might have
   * a field named {@code name}, which might be inherited. The result is true if the fields of such
   * a class are unknown because the class has not been attributed.
   *
   * @param path a location
   * @param name the name of a field
   * @return true if a class that encloses the innermost class that encloses {@code path} might have
   *     a field named {@code name}
   */
  private boolean enclosingClassHasField(TreePath path, Name name) {
    TreePath classPath = TreePathUtil.pathTillClass(path);
    TreePath p = classPath == null ? null : classPath.getParentPath();
    while (p != null) {
      if (p.getLeaf() instanceof ClassTree classTree) {
        TypeElement classElement = TreeUtils.elementFromDeclaration(classTree);
        if (classElement == null) {
          // The class has not been attributed, so its fields are unknown.
          return true;
        }
        for (VariableElement field :
            ElementUtils.getAllFieldsIn(classElement, factory.getElementUtils())) {
          if (field.getSimpleName().contentEquals(name)) {
            return true;
          }
        }
      }
      p = p.getParentPath();
    }
    return false;
  }

  /**
   * Returns true if {@code expression} is {@code this} or {@code super}, or is a chain of field
   * accesses and array accesses whose innermost receiver or array is {@code this} or {@code super},
   * such as {@code this.h} or {@code this.hs[0]}. Each field in such a chain might differ from the
   * one in the code where the expression was written: a standardized expression prints {@code
   * Outer.this} as "this", so reparsing it in an inner class that hides a field of {@code Outer}
   * resolves the field to the inner class's field.
   *
   * @param expression a Java expression
   * @return true if {@code expression} is {@code this} or {@code super}, or a chain of field and
   *     array accesses rooted at one of them
   */
  private static boolean isRootedAtThisOrSuper(JavaExpression expression) {
    while (true) {
      if (expression instanceof ThisReference || expression instanceof SuperReference) {
        return true;
      } else if (expression instanceof FieldAccess fieldAccess) {
        expression = fieldAccess.getReceiver();
      } else if (expression instanceof ArrayAccess arrayAccess) {
        expression = arrayAccess.getArray();
      } else {
        return false;
      }
    }
  }

  /**
   * Returns true if {@code expression} is a local variable, or is a chain of field accesses and
   * array accesses whose innermost receiver or array is a local variable, such as {@code h.g} or
   * {@code hs[0].g}. Reparsing such an expression at a different location might resolve the local
   * variable to a different variable with the same name, and so each field in the chain to a
   * different field.
   *
   * @param expression a Java expression
   * @return true if {@code expression} is a local variable, or a chain of field and array accesses
   *     rooted at one
   */
  private static boolean isRootedAtLocalVariable(JavaExpression expression) {
    return rootLocalVariable(expression) != null;
  }

  /**
   * Returns the local variable at which {@code expression} is rooted (see {@link
   * #isRootedAtLocalVariable}), or null if it is not rooted at a local variable.
   *
   * @param expression a Java expression
   * @return the local variable at which {@code expression} is rooted, or null
   */
  private static @Nullable LocalVariable rootLocalVariable(JavaExpression expression) {
    while (true) {
      if (expression instanceof LocalVariable localVariable) {
        return localVariable;
      } else if (expression instanceof FieldAccess fieldAccess) {
        expression = fieldAccess.getReceiver();
      } else if (expression instanceof ArrayAccess arrayAccess) {
        expression = arrayAccess.getArray();
      } else {
        return null;
      }
    }
  }

  /**
   * Returns true if an expression that was written elsewhere and that names {@code local} when
   * parsed at {@code path} might have named a different local variable, or a class, where it was
   * written. That is so if the outermost method, initializer, or field declaration that encloses
   * {@code path} (see {@link #outermostMember}), within which the facts of the store at {@code
   * path} and of the variables that the code at {@code path} captures are written, declares another
   * local variable or a class with the same name as {@code local}. It is also so if the unnamed
   * package contains a class with that name, if the outermost member cannot be determined, or if
   * the outermost member declares a variable with the same name that has not been attributed.
   *
   * <p>No other class matters, because a standardized expression prints the fully-qualified name of
   * a class. That name is a simple name only for a local class and for a top-level class in the
   * unnamed package.
   *
   * @param local a local variable, as parsed at {@code path}
   * @param path a location
   * @return true if an expression that names {@code local} at {@code path} might have named a
   *     different local variable, or a class, where it was written
   */
  private boolean mightDenoteSomethingElse(LocalVariable local, TreePath path) {
    return mightDenoteSomethingElse(local, path, type -> true);
  }

  /**
   * Like {@link #mightDenoteSomethingElse(LocalVariable, TreePath)}, but considers only the other
   * local variables whose type satisfies {@code typeTest}. This method considers each class with
   * the same name as {@code local}, regardless of {@code typeTest}, because a static field of the
   * class might have any type.
   *
   * @param local a local variable, as parsed at {@code path}
   * @param path a location
   * @param typeTest a test of the type of a local variable other than {@code local}
   * @return true if an expression that names {@code local} at {@code path} might have named a
   *     different local variable, whose type satisfies {@code typeTest}, or a class, where it was
   *     written
   */
  private boolean mightDenoteSomethingElse(
      LocalVariable local, TreePath path, Predicate<TypeMirror> typeTest) {
    Tree member = outermostMember(path);
    if (member == null) {
      return true;
    }
    @SuppressWarnings("signature:assignment") // an identifier is a fully-qualified name
    @FullyQualifiedName Name name = local.getElement().getSimpleName();
    if (factory.getElementUtils().getTypeElement(name) != null) {
      // The unnamed package contains a class with the same name.
      return true;
    }
    boolean[] found = {false};
    new TreeScanner<Void, Void>() {
      @Override
      public Void visitClass(ClassTree classTree, Void p) {
        if (classTree.getSimpleName().contentEquals(name)) {
          found[0] = true;
        }
        return super.visitClass(classTree, p);
      }

      @Override
      public Void visitVariable(VariableTree variableTree, Void p) {
        if (variableTree.getName().contentEquals(name)) {
          VariableElement declared = TreeUtils.elementFromDeclaration(variableTree);
          // If `declared` is null, the variable has not been attributed, so its type is unknown.
          // Compare LocalVariables rather than elements, because parsing an expression creates a
          // copy of the element of a local variable that is declared in a method body.
          if (declared == null
              || (!local.equals(new LocalVariable(declared)) && typeTest.test(declared.asType()))) {
            found[0] = true;
          }
        }
        return super.visitVariable(variableTree, p);
      }
    }.scan(member, null);
    return found[0];
  }

  /**
   * Returns the outermost method, initializer, or field declaration that encloses {@code path} and
   * that is a member of a class, or null if there is none. Code in a class that such a member
   * declares, such as a local class or an anonymous class, is within the member.
   *
   * @param path a location
   * @return the outermost member of a class, other than a class, that encloses {@code path}, or
   *     null if there is none
   */
  private static @Nullable Tree outermostMember(TreePath path) {
    Tree result = null;
    TreePath p = path;
    TreePath parent = p.getParentPath();
    while (parent != null) {
      Tree leaf = p.getLeaf();
      if (!(leaf instanceof ClassTree) && parent.getLeaf() instanceof ClassTree) {
        result = leaf;
      }
      p = parent;
      parent = p.getParentPath();
    }
    return result;
  }

  /**
   * Returns true if evaluating {@code expression} might read the variable that {@code target}
   * denotes, so that assigning {@code target} might change the value of {@code expression}. An
   * assignment of an array element does not affect an access of an array that cannot be the same
   * array, or an access whose index is a different integral literal. For example, if {@code cube}
   * is an {@code int[][][]}, then assigning {@code cube[0][0]} does not affect {@code cube[0]}, and
   * if {@code rows} is an {@code int[][]}, then assigning {@code rows[1]} does not affect {@code
   * rows[0].length}, but assigning {@code rows[i]} might. Likewise, an assignment of an instance
   * field does not affect an access of the field through a receiver that cannot be the same object
   * (see {@link TypesUtils#canAlias}). For example, if {@code Left} and {@code Right} are unrelated
   * classes that inherit the field {@code arr}, then assigning {@code left.arr} does not affect
   * {@code right.arr}. Unlike {@link #mightName(String, VariableElement, TreePath)}, this method
   * treats a method call as reading every field and every array element, unless the method reads
   * only immutable values (see {@link #readsOnlyImmutableValues}), as {@code Math.min(int, int)}
   * does.
   *
   * <p>{@code expression} must denote what it denotes at the assignment. That is so if it was
   * created from a part of the assignment, rather than parsed at a different location.
   *
   * @param expression a Java expression
   * @param target the Java expression for the left-hand side of an assignment
   * @return true if {@code expression} might read the variable that {@code target} denotes
   */
  public boolean mightRead(JavaExpression expression, JavaExpression target) {
    /* Sets {@code found} if the scanned expression might read the variable. */
    class ReadFinder extends JavaExpressionScanner<Void> {
      /* True if the scanned expression might read the variable. */
      boolean found = false;

      @Override
      protected Void visitLocalVariable(LocalVariable localVarExpr, Void p) {
        if (target instanceof LocalVariable targetLocal
            && localVarExpr.getElement().equals(targetLocal.getElement())) {
          found = true;
        }
        return super.visitLocalVariable(localVarExpr, p);
      }

      @Override
      protected Void visitFieldAccess(FieldAccess fieldAccessExpr, Void p) {
        // A static field is one variable, whatever class name qualifies it.
        if (target instanceof FieldAccess targetField
            && fieldAccessExpr.getField().equals(targetField.getField())
            && (fieldAccessExpr.isStatic()
                || TypesUtils.canAlias(
                    fieldAccessExpr.getReceiver().getType(),
                    targetField.getReceiver().getType(),
                    factory.types))) {
          found = true;
        }
        return super.visitFieldAccess(fieldAccessExpr, p);
      }

      @Override
      protected Void visitArrayAccess(ArrayAccess arrayAccessExpr, Void p) {
        if (target instanceof ArrayAccess targetAccess
            && mightBeSameElement(arrayAccessExpr, targetAccess)) {
          found = true;
        }
        return super.visitArrayAccess(arrayAccessExpr, p);
      }

      @Override
      protected Void visitMethodCall(MethodCall methodCallExpr, Void p) {
        // The call to `super.visitMethodCall` scans the receiver and the arguments, which might
        // read the variable even if the method does not.
        if (!(target instanceof LocalVariable) && !readsOnlyImmutableValues(methodCallExpr)) {
          found = true;
        }
        return super.visitMethodCall(methodCallExpr, p);
      }

      @Override
      protected Void visitUnknown(Unknown unknownExpr, Void p) {
        found = true;
        return super.visitUnknown(unknownExpr, p);
      }
    }
    ReadFinder finder = new ReadFinder();
    finder.scan(expression, null);
    return finder.found;
  }

  /**
   * Like {@link #mightRead(JavaExpression, JavaExpression)}, but parses {@code expression} at
   * {@code path}. Returns true if {@code expression} cannot be parsed.
   *
   * @param expression a standardized Java expression
   * @param target the Java expression for the left-hand side of an assignment
   * @param path the location of the assignment, or null if it is not known
   * @return true if {@code expression} might read the variable that {@code target} denotes
   */
  public boolean mightRead(String expression, JavaExpression target, @Nullable TreePath path) {
    if (path == null) {
      return true;
    }
    try {
      return mightRead(
          StringToJavaExpression.atPath(expression, path, factory.getChecker()), target);
    } catch (JavaExpressionParseException e) {
      return true;
    }
  }

  /**
   * Returns true if {@code access1} and {@code access2} might denote the same array element. They
   * do not if no array has elements of both of their types (see {@link
   * #mightBeElementsOfSameArray}). They also do not if their indices are integral literals with
   * different values, as in {@code a[0]} and {@code b[1]}, even if the two arrays are the same
   * array. This method compares only the two accesses themselves, not the array accesses within
   * them: {@code a[0][0]} and {@code a[1][0]} might denote the same element, because {@code a[0]}
   * and {@code a[1]} might be the same array.
   *
   * @param access1 an array access
   * @param access2 an array access
   * @return true if {@code access1} and {@code access2} might denote the same array element
   */
  private boolean mightBeSameElement(ArrayAccess access1, ArrayAccess access2) {
    Long index1 = integralLiteralValue(access1.getIndex());
    Long index2 = integralLiteralValue(access2.getIndex());
    if (index1 != null && index2 != null && !index1.equals(index2)) {
      return false;
    }
    return mightBeElementsOfSameArray(access1.getType(), access2.getType());
  }

  /**
   * Returns the value of {@code expression} if it is an integral literal, such as {@code 97},
   * {@code 0x61}, {@code 97L}, or {@code 'a'}, all of which have the same value. Returns null for
   * any other expression, even if it is a compile-time constant.
   *
   * @param expression a Java expression
   * @return the value of {@code expression}, or null if it is not an integral literal
   */
  private static @Nullable Long integralLiteralValue(JavaExpression expression) {
    if (!(expression instanceof ValueLiteral literal)) {
      return null;
    }
    Object value = literal.getValue();
    if (value instanceof Character c) {
      return (long) c;
    }
    return value instanceof Integer || value instanceof Long ? ((Number) value).longValue() : null;
  }

  /**
   * Returns true if one array might have both an element of static type {@code type1} and an
   * element of static type {@code type2}. For a primitive type, that is possible only if the two
   * types are the same. For two reference types, it might be possible even if the types differ,
   * because arrays are covariant: an {@code Object[]} might be an {@code int[][]}. This method is
   * conservative: it returns true for any two class or interface types, even unrelated ones.
   *
   * @param type1 the static type of an array access
   * @param type2 the static type of an array access
   * @return true if the two types might be those of accesses of the same array
   */
  private boolean mightBeElementsOfSameArray(TypeMirror type1, TypeMirror type2) {
    TypeMirror t1 = factory.types.erasure(type1);
    TypeMirror t2 = factory.types.erasure(type2);
    while (t1 instanceof ArrayType array1 && t2 instanceof ArrayType array2) {
      t1 = array1.getComponentType();
      t2 = array2.getComponentType();
    }
    if (t1.getKind().isPrimitive() || t2.getKind().isPrimitive()) {
      return t1.getKind() == t2.getKind();
    }
    if (t1.getKind() == TypeKind.ARRAY || t2.getKind() == TypeKind.ARRAY) {
      // Exactly one of the types is an array type.  The other might be a supertype of it, such as
      // Object.
      return factory.types.isSubtype(t1, t2) || factory.types.isSubtype(t2, t1);
    }
    return true;
  }

  /**
   * Returns the expressions that select which variable {@code target} denotes: the receiver of a
   * field access, or the array and the index of an array access. Returns an empty list for any
   * other expression, such as a local variable.
   *
   * @param target the Java expression for the left-hand side of an assignment
   * @return the expressions that select which variable {@code target} denotes
   */
  public static List<JavaExpression> selectors(JavaExpression target) {
    if (target instanceof FieldAccess fieldAccess) {
      return Collections.singletonList(fieldAccess.getReceiver());
    } else if (target instanceof ArrayAccess arrayAccess) {
      return List.of(arrayAccess.getArray(), arrayAccess.getIndex());
    } else {
      return Collections.emptyList();
    }
  }

  /**
   * Returns true if evaluating {@code ownOperand} and {@code otherOperands} might change which
   * variable {@code target} denotes, where {@code target} is the target of an assignment in {@code
   * ownOperand}. For example, {@code k = 1} changes what {@code rows[k]} denotes in {@code (rows[k]
   * = f(k = 1)) == saved}. The assignment itself might do so too: in {@code (rows[rows[0].length] =
   * incoming) == saved}, it changes the index if it assigns {@code rows[0]}. But in {@code
   * (cube[0][0] = incoming) == saved}, where {@code cube} is an {@code int[][][]}, it does not
   * change {@code cube[0]} (see {@link #mightRead(JavaExpression, JavaExpression)}). In {@code
   * (rows[index()] = incoming) == saved}, it might change the index, because {@code index()} might
   * read the assigned element.
   *
   * @param target the Java expression for the target of an assignment
   * @param ownOperand the operand of the comparison that contains the assignment, or the part of it
   *     that is an assignment node, whose expression might be another assignment node
   * @param otherOperands the other operand of the comparison; empty if the assignment is not
   *     considered as part of a comparison
   * @return true if evaluating {@code ownOperand} and {@code otherOperands} might change which
   *     variable {@code target} denotes
   */
  public boolean mightChangeSelector(
      JavaExpression target, Node ownOperand, Node... otherOperands) {
    for (JavaExpression selector : selectors(target)) {
      if (mightNameVariableAssignedIn(selector.toString(), otherOperands)
          || mightChangeValue(selector, ownOperand)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns true if evaluating {@code operand} might change the value of {@code selector}. Examines
   * the writes of a chain of assignments, such as {@code a = b = c}, using the types of their
   * targets (see {@link #mightRead(JavaExpression, JavaExpression)}), and examines the other
   * assignments in {@code operand} using {@link #mightNameVariableAssignedIn(String, Node...)}.
   *
   * @param selector an expression that selects which variable an assignment assigns
   * @param operand an operand of a comparison
   * @return true if evaluating {@code operand} might change the value of {@code selector}
   */
  private boolean mightChangeValue(JavaExpression selector, Node operand) {
    String selectorString = selector.toString();
    if (!mightNameVariableAssignedIn(selectorString, operand)) {
      // `mightNameVariableAssignedIn` ignores a method call that might read an assigned array
      // element.
      return mightReadElementAssignedInChain(selector, operand);
    }
    Node rest = operand;
    while (rest instanceof AssignmentNode assignment) {
      if (!(assignment.getTree() instanceof AssignmentTree)) {
        // The tree of a compound assignment, increment, or decrement does not separate its write
        // from the evaluation of its operands.
        return true;
      }
      Node assigned = assignment.getTarget();
      if (mightRead(selector, JavaExpression.fromNode(assigned))
          || mightNameVariableAssignedIn(selectorString, assigned)) {
        return true;
      }
      rest = assignment.getExpression();
    }
    return mightNameVariableAssignedIn(selectorString, rest);
  }

  /**
   * Returns true if {@code operand} is a chain of assignments, such as {@code a[0] = b[0] = c}, one
   * of which might change an array element that {@code selector} might read (see {@link
   * #mightRead(JavaExpression, JavaExpression)}). A self-assignment, such as {@code rows[index()] =
   * rows[index()]} where {@code index()} is pure, does not change an array element.
   *
   * @param selector an expression that selects which variable an assignment assigns
   * @param operand an operand of a comparison, or an assignment
   * @return true if a write of the chain might change an array element that {@code selector} reads
   */
  private boolean mightReadElementAssignedInChain(JavaExpression selector, Node operand) {
    Node rest = operand;
    while (rest instanceof AssignmentNode assignment) {
      JavaExpression assigned = JavaExpression.fromNode(assignment.getTarget());
      if (assigned instanceof ArrayAccess
          && mightRead(selector, assigned)
          && !(assignment.getTree() instanceof AssignmentTree assignmentTree
              && isSelfAssignment(assignmentTree))) {
        return true;
      }
      rest = assignment.getExpression();
    }
    return false;
  }

  /**
   * Returns true if the method that {@code methodCall} calls reads only immutable values, so that
   * no assignment of a field or an array element changes its result. That is so if {@code String},
   * a boxed primitive type, {@code Math}, or {@code StrictMath} declares the method, and the type
   * of each formal parameter is a primitive type, a boxed primitive type, or {@code String}.
   * Examples are {@code Math.min(int, int)}, {@code String.length()}, and {@code
   * Integer.intValue()}, which unboxes an {@code Integer}. A counterexample is {@code
   * String.valueOf(char[])}, which reads array elements.
   *
   * <p>This method does not examine the receiver expression and the argument expressions. For
   * example, it returns true for {@code Math.min(a[0], 3)}, even though evaluating {@code a[0]}
   * reads an array element.
   *
   * @param methodCall a method call
   * @return true if the method that {@code methodCall} calls reads only immutable values
   */
  private static boolean readsOnlyImmutableValues(MethodCall methodCall) {
    ExecutableElement method = methodCall.getElement();
    // Each of these classes is final, so no user-written method overrides `method`.
    TypeMirror declaringType = method.getEnclosingElement().asType();
    if (!(TypesUtils.isString(declaringType)
        || TypesUtils.isBoxedPrimitive(declaringType)
        || TypesUtils.isDeclaredOfName(declaringType, "java.lang.Math")
        || TypesUtils.isDeclaredOfName(declaringType, "java.lang.StrictMath"))) {
      return false;
    }
    for (VariableElement parameter : method.getParameters()) {
      TypeMirror parameterType = parameter.asType();
      if (!TypesUtils.isPrimitiveOrBoxed(parameterType) && !TypesUtils.isString(parameterType)) {
        return false;
      }
    }
    return true;
  }

  /**
   * Returns a regular expression for {@link #textMightName}. For a field, it matches text that
   * might name the field. For a local variable, it matches the variable's name when not followed by
   * an identifier character or "("; {@link #textMightName} examines the preceding code point, which
   * a regular expression's lookbehind does not reliably do for a supplementary character.
   *
   * @param variable a local variable (including a formal parameter) or a field
   * @return a regular expression for {@link #textMightName}
   */
  private Pattern namePattern(VariableElement variable) {
    String name = variable.getSimpleName().toString();
    if (variable.getKind().isField()) {
      return fieldNamePatterns.computeIfAbsent(
          name,
          n -> Pattern.compile("\\." + Pattern.quote(n) + "(?![\\p{javaJavaIdentifierPart}(])"));
    } else {
      // Not followed by an identifier character or "(" (a method call).
      return localVariableNamePatterns.computeIfAbsent(
          name, n -> Pattern.compile(Pattern.quote(n) + "(?![\\p{javaJavaIdentifierPart}(])"));
    }
  }

  /**
   * Maps a local variable's name to a regular expression for {@link #textMightName}. See {@link
   * #namePattern}.
   */
  private final Map<String, Pattern> localVariableNamePatterns = new HashMap<>();

  /**
   * Maps a field's name to a regular expression that matches text that might name it. See {@link
   * #namePattern}.
   */
  private final Map<String, Pattern> fieldNamePatterns = new HashMap<>();
}
