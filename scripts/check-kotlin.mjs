import fs from 'node:fs';
import path from 'node:path';

const ROOT = process.cwd();
const APP_SRC_DIR = path.join(ROOT, 'app', 'src');

function walkFiles(dir, extFilter, out = []) {
  if (!fs.existsSync(dir)) return out;
  for (const entry of fs.readdirSync(dir, { withFileTypes: true })) {
    const full = path.join(dir, entry.name);
    if (entry.isDirectory()) {
      walkFiles(full, extFilter, out);
    } else if (extFilter(full)) {
      out.push(full);
    }
  }
  return out;
}

/**
 * Strips comments (including nested Kotlin block comments), string literals,
 * raw triple-quoted strings, and char literals while preserving line numbers.
 */
function stripKotlinLiteralsAndComments(src) {
  const out = [];
  let i = 0;
  const n = src.length;
  let blockDepth = 0;
  let inLine = false;
  let inStr = false;
  let inRaw = false;

  while (i < n) {
    const ch = src[i];
    if (inLine) {
      if (ch === '\n') {
        inLine = false;
        out.push('\n');
      } else {
        out.push(' ');
      }
      i += 1;
    } else if (blockDepth > 0) {
      if (ch === '/' && src[i + 1] === '*') {
        blockDepth += 1;
        out.push('  ');
        i += 2;
      } else if (ch === '*' && src[i + 1] === '/') {
        blockDepth -= 1;
        out.push('  ');
        i += 2;
      } else {
        out.push(ch === '\n' ? '\n' : ' ');
        i += 1;
      }
    } else if (inRaw) {
      if (ch === '"' && src[i + 1] === '"' && src[i + 2] === '"') {
        inRaw = false;
        out.push('   ');
        i += 3;
      } else {
        out.push(ch === '\n' ? '\n' : ' ');
        i += 1;
      }
    } else if (inStr) {
      if (ch === '\\') {
        out.push('  ');
        i += 2;
      } else if (ch === '"') {
        inStr = false;
        out.push(' ');
        i += 1;
      } else {
        out.push(ch === '\n' ? '\n' : ' ');
        i += 1;
      }
    } else {
      if (ch === '/' && src[i + 1] === '/') {
        inLine = true;
        out.push('  ');
        i += 2;
      } else if (ch === '/' && src[i + 1] === '*') {
        blockDepth += 1;
        out.push('  ');
        i += 2;
      } else if (ch === '"' && src[i + 1] === '"' && src[i + 2] === '"') {
        inRaw = true;
        out.push('   ');
        i += 3;
      } else if (ch === '"') {
        inStr = true;
        out.push(' ');
        i += 1;
      } else if (ch === "'") {
        out.push(' ');
        i += 1;
        if (i < n && src[i] === '\\') {
          out.push('  ');
          i += 2;
        } else if (i < n) {
          out.push(' ');
          i += 1;
        }
        if (i < n && src[i] === "'") {
          out.push(' ');
          i += 1;
        }
      } else {
        out.push(ch);
        i += 1;
      }
    }
  }
  return { stripped: out.join(''), unclosedBlock: blockDepth > 0, unclosedStr: inStr || inRaw };
}

function lineNumberAt(text, idx) {
  let line = 1;
  for (let i = 0; i < idx; i++) {
    if (text[i] === '\n') line += 1;
  }
  return line;
}

function findMatchingParen(s, openIdx) {
  let depth = 0;
  for (let i = openIdx; i < s.length; i++) {
    if (s[i] === '(') depth += 1;
    else if (s[i] === ')') {
      depth -= 1;
      if (depth === 0) return i;
    }
  }
  return -1;
}

function splitTopLevelCommas(s) {
  const parts = [];
  let cur = '';
  let dp = 0;
  let db = 0;
  let dg = 0;
  for (let i = 0; i < s.length; i++) {
    const ch = s[i];
    if (ch === '(') dp += 1;
    else if (ch === ')') dp -= 1;
    else if (ch === '[') db += 1;
    else if (ch === ']') db -= 1;
    else if (ch === '<') dg += 1;
    else if (ch === '>') dg = Math.max(0, dg - 1);
    else if (ch === ',' && dp === 0 && db === 0 && dg === 0) {
      parts.push(cur);
      cur = '';
      continue;
    }
    cur += ch;
  }
  if (cur.length > 0) parts.push(cur);
  return parts;
}

const MATH_SYMBOLS = [
  'abs', 'sin', 'cos', 'tan', 'asin', 'acos', 'atan', 'atan2',
  'sqrt', 'pow', 'min', 'max', 'floor', 'ceil', 'round', 'hypot',
  'ln', 'log10', 'exp', 'sign', 'PI',
];

const COMMON_EXPLICIT_IMPORTS = {
  GLES20: 'android.opengl.GLES20',
  Matrix: 'android.opengl.Matrix',
  Log: 'android.util.Log',
  SystemClock: 'android.os.SystemClock',
  ByteBuffer: 'java.nio.ByteBuffer',
  ByteOrder: 'java.nio.ByteOrder',
  FloatBuffer: 'java.nio.FloatBuffer',
  ShortBuffer: 'java.nio.ShortBuffer',
  IntBuffer: 'java.nio.IntBuffer',
};

const BUILTIN_TYPES = new Set([
  'Any', 'Unit', 'Nothing', 'Boolean', 'Byte', 'Short', 'Int', 'Long', 'Float', 'Double', 'Char', 'String',
  'Array', 'ByteArray', 'ShortArray', 'IntArray', 'LongArray', 'FloatArray', 'DoubleArray', 'CharArray', 'BooleanArray',
  'List', 'MutableList', 'Set', 'MutableSet', 'Map', 'MutableMap', 'Pair', 'Triple', 'Sequence', 'Iterable', 'Collection',
  'Comparable', 'Throwable', 'Exception', 'RuntimeException', 'IllegalArgumentException', 'IllegalStateException',
  'SecurityException', 'UnsupportedOperationException', 'IndexOutOfBoundsException', 'NullPointerException',
  'OutOfMemoryError', 'InterruptedException', 'Error', 'Enum', 'Annotation', 'Thread', 'Runnable', 'System',
  'Math', 'Runtime', 'StringBuilder', 'Object', 'Class', 'Charsets', 'Suppress', 'JvmStatic', 'JvmField',
  'JvmOverloads', 'Deprecated', 'Override', 'ArrayDeque', 'HashMap', 'LinkedHashMap', 'HashSet', 'ArrayList',
  'Result', 'Lazy', 'Regex', 'MatchResult', 'Number', 'CharSequence', 'AutoCloseable', 'Closeable',
  'ClosedFloatingPointRange', 'IntRange', 'LongRange', 'CharRange', 'R', 'BuildConfig', 'TODO',
]);

const WILDCARD_EXTERNAL_OK = new Set([
  'android.opengl', 'androidx.compose.ui.graphics', 'androidx.compose.runtime',
  'androidx.compose.foundation.layout', 'androidx.compose.material3', 'androidx.compose.ui',
  'androidx.compose.ui.text', 'androidx.compose.ui.unit', 'java.nio', 'java.io',
  'kotlinx.coroutines',
]);

const errors = [];
const ktFiles = walkFiles(APP_SRC_DIR, (f) => f.endsWith('.kt')).sort();

if (ktFiles.length === 0) {
  console.error('[check-kotlin] No Kotlin files found under app/src.');
  process.exit(1);
}

const pkgSymbols = new Map();
const projParams = new Map();
const parsedFiles = [];

for (const file of ktFiles) {
  const rel = path.relative(ROOT, file).replace(/\\/g, '/');
  const raw = fs.readFileSync(file, 'utf8');
  const { stripped, unclosedBlock, unclosedStr } = stripKotlinLiteralsAndComments(raw);

  if (unclosedBlock) errors.push(`${rel}: unclosed block comment /* ... */`);
  if (unclosedStr) errors.push(`${rel}: unclosed string literal`);

  // Check bracket balance
  const stack = [];
  const pairs = { ')': '(', '}': '{', ']': '[' };
  for (let i = 0; i < stripped.length; i++) {
    const ch = stripped[i];
    if (ch === '(' || ch === '{' || ch === '[') {
      stack.push({ ch, idx: i });
    } else if (ch === ')' || ch === '}' || ch === ']') {
      if (stack.length === 0 || stack[stack.length - 1].ch !== pairs[ch]) {
        errors.push(`${rel}:${lineNumberAt(stripped, i)}: unexpected closing '${ch}'`);
        break;
      }
      stack.pop();
    }
  }
  if (stack.length > 0) {
    const top = stack[stack.length - 1];
    errors.push(`${rel}:${lineNumberAt(stripped, top.idx)}: unclosed '${top.ch}'`);
  }

  const pkgMatch = stripped.match(/^\s*package\s+([A-Za-z0-9_.]+)/m);
  const pkg = pkgMatch ? pkgMatch[1] : '';

  const decls = new Set();
  for (const m of stripped.matchAll(/\b(?:class|interface|object|enum\s+class|typealias|fun|val|var)\s+([A-Z][A-Za-z0-9_]*)/g)) {
    decls.add(m[1]);
  }
  if (!pkgSymbols.has(pkg)) pkgSymbols.set(pkg, new Set());
  for (const d of decls) pkgSymbols.get(pkg).add(d);

  // Collect project function / class constructor parameter names
  for (const m of stripped.matchAll(/\b(?:fun|class|interface)\s+(?:<[^>]+>\s*)?(?:[A-Za-z_]\w*\.)?([A-Za-z_]\w*)\s*(?:<[^>]+>\s*)?(?:constructor\s*)?\(/g)) {
    const name = m[1];
    const pStart = m.index + m[0].length;
    const pEnd = findMatchingParen(stripped, pStart - 1);
    if (pEnd < 0) continue;
    const paramsStr = stripped.slice(pStart, pEnd);
    if (!projParams.has(name)) projParams.set(name, new Set());
    const pSet = projParams.get(name);
    for (const arg of splitTopLevelCommas(paramsStr)) {
      const am = arg.match(/\b([A-Za-z_]\w*)\s*:/);
      if (am) pSet.add(am[1]);
    }
  }

  parsedFiles.push({ file, rel, raw, stripped, pkg, decls });
}

for (const { rel, raw, stripped, pkg, decls } of parsedFiles) {
  const importedNames = new Set();
  const wildcardPkgs = new Set();
  const importFulls = new Set();

  for (const m of raw.matchAll(/^\s*import\s+([A-Za-z0-9_.*]+)(?:\s+as\s+([A-Za-z_]\w*))?/gm)) {
    const imp = m[1];
    const alias = m[2];
    importFulls.add(imp);
    if (imp.endsWith('.*')) {
      wildcardPkgs.add(imp.slice(0, -2));
    } else if (alias) {
      importedNames.add(alias);
    } else {
      importedNames.add(imp.split('.').pop());
    }
  }

  const body = stripped.replace(/^\s*(?:package|import)\s+.*$/gm, '');
  const localFuns = new Set();
  for (const m of body.matchAll(/\bfun\s+([A-Za-z_]\w*)\s*\(/g)) {
    localFuns.add(m[1]);
  }

  // 1. Check kotlin.math.* imports
  const hasMathStar = wildcardPkgs.has('kotlin.math');
  if (!hasMathStar) {
    for (const sym of MATH_SYMBOLS) {
      if (importFulls.has(`kotlin.math.${sym}`) || localFuns.has(sym)) continue;
      const re = sym === 'PI'
        ? /(?<![.\w])PI(?![\w])/g
        : new RegExp(`(?<![.\\w])${sym}\\s*\\(`, 'g');
      const m = re.exec(body);
      if (m) {
        errors.push(`${rel}:${lineNumberAt(body, m.index)}: missing 'import kotlin.math.${sym}'`);
      }
    }
  }

  // 2. Check common GL / NIO / Android classes if used bare
  for (const [sym, fqn] of Object.entries(COMMON_EXPLICIT_IMPORTS)) {
    const pkgPrefix = fqn.slice(0, fqn.lastIndexOf('.'));
    if (importedNames.has(sym) || wildcardPkgs.has(pkgPrefix) || decls.has(sym)) continue;
    const re = new RegExp(`(?<![.\\w@])\\b${sym}\\b(?=\\s*[.(])`, 'g');
    const m = re.exec(body);
    if (m) {
      errors.push(`${rel}:${lineNumberAt(body, m.index)}: missing 'import ${fqn}'`);
    }
  }

  // 3. Check unresolved PascalCase project/JDK types (only in app/src/main to keep test mocks flexible)
  if (rel.startsWith('app/src/main/')) {
    const samePkg = pkgSymbols.get(pkg) || new Set();
    const tpNames = new Set();
    for (const m of body.matchAll(/<\s*([A-Z]\w*(?:\s*:\s*[^,>]+)?(?:\s*,\s*[A-Z]\w*(?:\s*:\s*[^,>]+)?)*)\s*>/g)) {
      for (const t of m[1].split(',')) {
        tpNames.add(t.trim().split(':')[0].trim());
      }
    }

    let hasExternalWildcard = false;
    for (const wp of wildcardPkgs) {
      if (WILDCARD_EXTERNAL_OK.has(wp)) {
        hasExternalWildcard = true;
        break;
      }
    }

    if (!hasExternalWildcard) {
      for (const m of body.matchAll(/(?<![.\w@])([A-Z][A-Za-z0-9_]*[a-z][A-Za-z0-9_]*)\b/g)) {
        const ident = m[1];
        if (
          BUILTIN_TYPES.has(ident) ||
          importedNames.has(ident) ||
          samePkg.has(ident) ||
          decls.has(ident) ||
          tpNames.has(ident)
        ) {
          continue;
        }
        let foundInWildcard = false;
        for (const wp of wildcardPkgs) {
          if (pkgSymbols.get(wp)?.has(ident)) {
            foundInWildcard = true;
            break;
          }
        }
        if (!foundInWildcard) {
          errors.push(`${rel}:${lineNumberAt(body, m.index)}: unresolved symbol/type '${ident}' (missing import?)`);
        }
      }
    }
  }

  // 4. Validate named arguments on calls to project functions/constructors
  for (const m of body.matchAll(/\b([A-Za-z_]\w*)\s*\(/g)) {
    const cname = m[1];
    const validParams = projParams.get(cname);
    if (!validParams || validParams.size === 0) continue;
    const openIdx = m.index + m[0].length - 1;
    const closeIdx = findMatchingParen(body, openIdx);
    if (closeIdx < 0) continue;
    const argsStr = body.slice(openIdx + 1, closeIdx);
    for (const arg of splitTopLevelCommas(argsStr)) {
      const nm = arg.match(/^\s*([A-Za-z_]\w*)\s*=(?!=)/);
      if (nm && !validParams.has(nm[1])) {
        errors.push(
          `${rel}:${lineNumberAt(body, m.index)}: unknown named argument '${nm[1]}' in call to '${cname}' (known: ${[...validParams].sort().join(', ')})`
        );
      }
    }
  }
}

// 5. Basic XML tag balance check for AndroidManifest.xml and res/**/*.xml
const xmlFiles = walkFiles(path.join(APP_SRC_DIR, 'main'), (f) => f.endsWith('.xml')).sort();
for (const xf of xmlFiles) {
  const rel = path.relative(ROOT, xf);
  const xml = fs.readFileSync(xf, 'utf8')
    .replace(/<!--[\s\S]*?-->/g, '')
    .replace(/<\?[\s\S]*?\?>/g, '');
  const stack = [];
  for (const m of xml.matchAll(/<\/?([A-Za-z_][\w:.-]*)(?:\s[^<>]*?)?(\/?)>/g)) {
    const full = m[0];
    const tag = m[1];
    const selfClose = m[2] === '/';
    if (full.startsWith('</')) {
      if (stack.length === 0 || stack[stack.length - 1] !== tag) {
        errors.push(`${rel}: mismatched XML closing tag </${tag}>`);
        break;
      }
      stack.pop();
    } else if (!selfClose) {
      stack.push(tag);
    }
  }
  if (stack.length > 0) {
    errors.push(`${rel}: unclosed XML tag <${stack[stack.length - 1]}>`);
  }
}

if (errors.length > 0) {
  console.error(`\n[check-kotlin] Found ${errors.length} Android/Kotlin preflight error(s):`);
  for (const err of errors) {
    console.error(`  - ${err}`);
  }
  process.exit(1);
}

console.log(`[check-kotlin] Verified ${ktFiles.length} Kotlin files and ${xmlFiles.length} XML files: OK`);
