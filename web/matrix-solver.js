// ═══════════════════════════════════════════════════════════════
// STATE
// ═══════════════════════════════════════════════════════════════
const state = {
  rowsA: 3, colsA: 3,
  rowsB: 3, colsB: 3,
  category: 'basic',
  operation: null,
  format: 'decimal',
  precision: 4,
  lastResult: null,
  lastResultType: null  // 'matrix' | 'scalar' | 'decomp' | 'eigen' | 'ortho'
};

const MIN_DIM = 1, MAX_DIM = 10;

// ═══════════════════════════════════════════════════════════════
// OPERATION DEFINITIONS
// ═══════════════════════════════════════════════════════════════
const OPERATIONS = {
  basic: [
    { id: 'add',       label: 'Add',          sym: 'A+B',     needsB: true, desc: 'A + B' },
    { id: 'subtract',  label: 'Subtract',     sym: 'A−B',     needsB: true, desc: 'A − B' },
    { id: 'multiply',  label: 'Multiply',     sym: 'A×B',     needsB: true, desc: 'A × B' },
    { id: 'hadamard',  label: 'Hadamard',     sym: 'A∘B',     needsB: true, desc: 'A ⊙ B (element-wise)' },
    { id: 'kronecker', label: 'Kronecker',    sym: 'A⊗B',     needsB: true, desc: 'A ⊗ B' },
  ],
  single: [
    { id: 'transpose',   label: 'Transpose',     sym: 'Aᵀ',     needsB: false, desc: 'Aᵀ' },
    { id: 'determinant', label: 'Determinant',   sym: 'det',    needsB: false, desc: 'det(A)' },
    { id: 'trace',       label: 'Trace',         sym: 'tr',     needsB: false, desc: 'tr(A)' },
    { id: 'rank',        label: 'Rank',          sym: 'rank',   needsB: false, desc: 'rank(A)' },
    { id: 'inverse',     label: 'Inverse',       sym: 'A⁻¹',    needsB: false, desc: 'A⁻¹' },
    { id: 'pseudoinverse', label: 'Pseudoinverse', sym: 'A⁺',  needsB: false, desc: 'A⁺ (Moore-Penrose)' },
    { id: 'rref',        label: 'RREF',          sym: 'RREF',   needsB: false, desc: 'Row Reduced Echelon Form' },
    { id: 'orthogonal',  label: 'Orthogonality', sym: 'AᵀA=I?', needsB: false, desc: 'Check if AᵀA = I' },
  ],
  spectral: [
    { id: 'eigen',    label: 'Eigenvalues',  sym: 'eig',   needsB: false, desc: 'Eigenvalues & Eigenvectors' },
    { id: 'lu',       label: 'LU Decomp',    sym: 'LU',    needsB: false, desc: 'LU Decomposition' },
    { id: 'qr',       label: 'QR Decomp',    sym: 'QR',    needsB: false, desc: 'QR Decomposition' },
    { id: 'svd',      label: 'SVD',          sym: 'SVD',   needsB: false, desc: 'Singular Value Decomposition' },
    { id: 'cholesky', label: 'Cholesky',     sym: 'LLᵀ',   needsB: false, desc: 'Cholesky Decomposition' },
  ]
};

// ═══════════════════════════════════════════════════════════════
// MATRIX GRID INPUT
// ═══════════════════════════════════════════════════════════════
function renderGrid(which) {
  const rows = state['rows' + which];
  const cols = state['cols' + which];
  const container = document.getElementById('grid' + which);
  const oldVals = readMatrixFromGrid(which);
  let html = '<table>';
  for (let i = 0; i < rows; i++) {
    html += '<tr>';
    for (let j = 0; j < cols; j++) {
      const v = (oldVals && oldVals[i] && oldVals[i][j] !== undefined) ? oldVals[i][j] : '';
      html += `<td><input type="text" data-mat="${which}" data-r="${i}" data-c="${j}" value="${v}" oninput="onInputChange()" /></td>`;
    }
    html += '</tr>';
  }
  html += '</table>';
  container.innerHTML = html;
}

function readMatrixFromGrid(which) {
  const inputs = document.querySelectorAll(`input[data-mat="${which}"]`);
  if (inputs.length === 0) return null;
  const rows = state['rows' + which];
  const cols = state['cols' + which];
  const mat = Array.from({ length: rows }, () => new Array(cols).fill(0));
  let hasAny = false;
  inputs.forEach(inp => {
    const r = +inp.dataset.r, c = +inp.dataset.c;
    const v = parseValue(inp.value);
    mat[r][c] = v;
    if (inp.value.trim() !== '') hasAny = true;
  });
  return hasAny ? mat : null;
}

function parseValue(str) {
  str = str.trim();
  if (str === '') return 0;
  if (str.includes('/')) {
    const parts = str.split('/');
    if (parts.length === 2) {
      const num = parseFloat(parts[0]);
      const den = parseFloat(parts[1]);
      if (den !== 0) return num / den;
    }
  }
  const n = parseFloat(str);
  return isNaN(n) ? 0 : n;
}

function stepDim(which, dim, delta) {
  const key = dim + which;
  const newVal = state[key] + delta;
  if (newVal < MIN_DIM || newVal > MAX_DIM) return;
  state[key] = newVal;
  document.getElementById(key + '-val').textContent = newVal;
  renderGrid(which);
}

// ═══════════════════════════════════════════════════════════════
// PRESETS
// ═══════════════════════════════════════════════════════════════
function preset(which, type) {
  const rows = state['rows' + which];
  const cols = state['cols' + which];
  const inputs = document.querySelectorAll(`input[data-mat="${which}"]`);
  inputs.forEach(inp => {
    const r = +inp.dataset.r, c = +inp.dataset.c;
    let v = '';
    switch (type) {
      case 'identity': v = (r === c && r < Math.min(rows, cols)) ? '1' : '0'; break;
      case 'zero': v = '0'; break;
      case 'random': v = (Math.random() * 20 - 10).toFixed(2); break;
      case 'clear': v = ''; break;
    }
    inp.value = v;
  });
}

function swapAB() {
  [state.rowsA, state.rowsB] = [state.rowsB, state.rowsA];
  [state.colsA, state.colsB] = [state.colsB, state.colsA];
  document.getElementById('rowsA-val').textContent = state.rowsA;
  document.getElementById('colsA-val').textContent = state.colsA;
  document.getElementById('rowsB-val').textContent = state.rowsB;
  document.getElementById('colsB-val').textContent = state.colsB;
  const aInputs = [...document.querySelectorAll('input[data-mat="A"]')];
  const bInputs = [...document.querySelectorAll('input[data-mat="B"]')];
  renderGrid('A'); renderGrid('B');
  const newA = document.querySelectorAll('input[data-mat="A"]');
  const newB = document.querySelectorAll('input[data-mat="B"]');
  bInputs.forEach((inp, i) => { if (newA[i]) newA[i].value = inp.value; });
  aInputs.forEach((inp, i) => { if (newB[i]) newB[i].value = inp.value; });
}

function pasteCSV(which) {
  const text = document.getElementById('paste' + which).value.trim();
  if (!text) return;
  const rows = text.split(/\n/).map(r => r.split(/[\t,]/));
  const rCount = Math.min(rows.length, MAX_DIM);
  const cCount = Math.min(Math.max(...rows.map(r => r.length)), MAX_DIM);
  state['rows' + which] = rCount;
  state['cols' + which] = cCount;
  document.getElementById('rows' + which + '-val').textContent = rCount;
  document.getElementById('cols' + which + '-val').textContent = cCount;
  renderGrid(which);
  const inputs = document.querySelectorAll(`input[data-mat="${which}"]`);
  inputs.forEach(inp => {
    const r = +inp.dataset.r, c = +inp.dataset.c;
    inp.value = (rows[r] && rows[r][c] !== undefined) ? rows[r][c].trim() : '0';
  });
  showToast('Pasted into Matrix ' + which);
}

// ═══════════════════════════════════════════════════════════════
// CATEGORY & OPERATION UI
// ═══════════════════════════════════════════════════════════════
function setCategory(cat) {
  state.category = cat;
  document.querySelectorAll('.cat-tab').forEach(t => {
    t.classList.toggle('active', t.dataset.cat === cat);
  });
  const titles = { basic: 'Basic & Binary Operations', single: 'Single-Matrix Properties & Transform', spectral: 'Spectral & Decomposition Analysis' };
  document.getElementById('ops-title').textContent = titles[cat];
  renderOps();
}

function renderOps() {
  const grid = document.getElementById('ops-grid');
  const ops = OPERATIONS[state.category];
  grid.innerHTML = ops.map(op => `
    <button class="op-btn" onclick="executeOp('${op.id}')">
      <span class="sym">${op.sym}</span>
      <span class="label">${op.label}</span>
    </button>
  `).join('');
}

function executeOp(opId) {
  const allOps = [...OPERATIONS.basic, ...OPERATIONS.single, ...OPERATIONS.spectral];
  const op = allOps.find(o => o.id === opId);
  if (!op) return;
  state.operation = op;
  document.getElementById('panelB').classList.toggle('hidden', !op.needsB);
  const err = validateOp(op);
  const errBox = document.getElementById('errorBox');
  if (err) {
    errBox.innerHTML = `<div class="error-msg">${err}</div>`;
    document.getElementById('resultDisplay').innerHTML = '';
    return;
  }
  errBox.innerHTML = '';
  try {
    const result = computeOp(op);
    state.lastResult = result.data;
    state.lastResultType = result.type;
    state.lastFormula = result.formula || '';
    renderResult(result);
    renderFormula(op, result);
  } catch (e) {
    errBox.innerHTML = `<div class="error-msg">Computation error: ${e.message}</div>`;
    document.getElementById('resultDisplay').innerHTML = '';
  }
}

function validateOp(op) {
  const A = readMatrixFromGrid('A');
  if (!A) return 'Matrix A is empty. Please enter some values.';
  const rowsA = A.length, colsA = A[0].length;
  if (op.needsB) {
    const B = readMatrixFromGrid('B');
    if (!B) return 'Matrix B is empty. Please enter some values.';
    const rowsB = B.length, colsB = B[0].length;
    switch (op.id) {
      case 'add':
      case 'subtract':
      case 'hadamard':
        if (rowsA !== rowsB || colsA !== colsB)
          return `Dimension mismatch: A is ${rowsA}×${colsA}, B is ${rowsB}×${colsB}. ${op.label} requires identical dimensions.`;
        break;
      case 'multiply':
        if (colsA !== rowsB)
          return `Dimension mismatch: A is ${rowsA}×${colsA}, B is ${rowsB}×${colsB}. Multiplication requires columns of A = rows of B.`;
        break;
    }
  } else {
    switch (op.id) {
      case 'determinant':
      case 'inverse':
      case 'cholesky':
        if (rowsA !== colsA) return `${op.label} requires a square matrix. A is ${rowsA}×${colsA}.`;
        break;
      case 'eigen':
        if (rowsA !== colsA) return `Eigenvalues require a square matrix. A is ${rowsA}×${colsA}.`;
        break;
    }
  }
  return null;
}

// ═══════════════════════════════════════════════════════════════
// COMPUTATION
// ═══════════════════════════════════════════════════════════════
function computeOp(op) {
  const A = readMatrixFromGrid('A');
  const mB = op.needsB ? readMatrixFromGrid('B') : null;
  switch (op.id) {
    case 'add':       return matrixResult(math.add(A, mB), 'A + B', 'C = A + B, where c_ij = a_ij + b_ij');
    case 'subtract':  return matrixResult(math.subtract(A, mB), 'A − B', 'C = A − B, where c_ij = a_ij − b_ij');
    case 'multiply':  return matrixResult(math.multiply(A, mB), 'A × B', 'C = A × B, where c_ij = Σ a_ik · b_kj');
    case 'hadamard':  return matrixResult(hadamardProduct(A, mB), 'A ⊙ B', 'C = A ⊙ B, where c_ij = a_ij · b_ij (element-wise)');
    case 'kronecker': return matrixResult(kroneckerProduct(A, mB), 'A ⊗ B', 'C = A ⊗ B, each a_ij replaced by a_ij · B');
    case 'transpose':   return matrixResult(math.transpose(A), 'Aᵀ', 'Aᵀ where (Aᵀ)_ij = a_ji');
    case 'determinant': {
      const d = math.det(A);
      return scalarResult(d, 'det(A)', `det(A) computed via LU decomposition. ${Math.abs(d) < 1e-10 ? '⚠️ Matrix is singular (det ≈ 0).' : ''}`);
    }
    case 'trace':       return scalarResult(math.trace(A), 'tr(A)', 'tr(A) = Σ a_ii (sum of diagonal elements)');
    case 'rank':        return scalarResult(matrixRank(A), 'rank(A)', 'rank(A) = number of non-zero rows in RREF');
    case 'inverse': {
      const det = math.det(A);
      if (Math.abs(det) < 1e-12) throw new Error('Matrix is singular (det = 0), inverse does not exist.');
      return matrixResult(math.inv(A), 'A⁻¹', 'A⁻¹ such that A · A⁻¹ = I. Computed via Gauss-Jordan elimination.');
    }
    case 'pseudoinverse': return matrixResult(pseudoInverse(A), 'A⁺', 'A⁺ = V · Σ⁺ · Uᵀ (Moore-Penrose pseudoinverse via SVD)');
    case 'rref':        return matrixResult(rref(A), 'RREF(A)', 'Row Reduced Echelon Form: leading 1s, zeros above and below');
    case 'orthogonal':  return orthoResult(A);
    case 'eigen':       return eigenResult(A);
    case 'lu':          return luResult(A);
    case 'qr':          return qrResult(A);
    case 'svd':         return svdResult(A);
    case 'cholesky':    return cholResult(A);
  }
}

function hadamardProduct(A, B) {
  return A.map((row, i) => row.map((v, j) => v * B[i][j]));
}
function kroneckerProduct(A, B) {
  const rA = A.length, cA = A[0].length, rB = B.length, cB = B[0].length;
  const C = Array.from({ length: rA * rB }, () => new Array(cA * cB).fill(0));
  for (let i = 0; i < rA; i++)
    for (let j = 0; j < cA; j++)
      for (let k = 0; k < rB; k++)
        for (let l = 0; l < cB; l++)
          C[i*rB+k][j*cB+l] = A[i][j] * B[k][l];
  return C;
}

function rref(A) {
  const m = A.length, n = A[0].length;
  const R = A.map(r => [...r]);
  let lead = 0;
  for (let r = 0; r < m && lead < n; r++) {
    let i = r;
    while (i < m && Math.abs(R[i][lead]) < 1e-10) { i++; }
    if (i === m) { lead++; r--; continue; }
    [R[i], R[r]] = [R[r], R[i]];
    const lv = R[r][lead];
    for (let j = 0; j < n; j++) R[r][j] /= lv;
    for (let i = 0; i < m; i++) {
      if (i !== r) {
        const f = R[i][lead];
        for (let j = 0; j < n; j++) R[i][j] -= f * R[r][j];
      }
    }
    lead++;
  }
  for (let i = 0; i < m; i++)
    for (let j = 0; j < n; j++)
      if (Math.abs(R[i][j]) < 1e-10) R[i][j] = 0;
  return R;
}

function matrixRank(A) {
  const R = rref(A);
  let rank = 0;
  for (let i = 0; i < Math.min(R.length, R[0].length); i++)
    if (Math.abs(R[i][i]) > 1e-10) rank++;
  return rank;
}

function pseudoInverse(A) {
  const svd = numeric.svd(A);
  const U = svd.U, S = svd.S, V = svd.V;
  const m = A.length, n = A[0].length;
  const tol = 1e-10 * Math.max(m, n) * (S[0] || 1);
  const Splus = Array.from({ length: n }, () => new Array(m).fill(0));
  for (let i = 0; i < S.length; i++)
    if (Math.abs(S[i]) > tol) Splus[i][i] = 1 / S[i];
  const VSplus = numeric.dot(V, Splus);
  const Ut = numeric.transpose(U);
  return numeric.dot(VSplus, Ut);
}

function orthoResult(A) {
  const At = math.transpose(A);
  const AtA = math.multiply(At, A);
  const n = AtA.length;
  let isOrtho = true;
  for (let i = 0; i < n; i++)
    for (let j = 0; j < n; j++) {
      const expected = (i === j) ? 1 : 0;
      if (Math.abs(AtA[i][j] - expected) > 1e-9) isOrtho = false;
    }
  return { type: 'ortho', data: { isOrtho, AtA }, formula: 'A is orthogonal iff AᵀA = I. Checking AᵀA with tolerance 10⁻⁹.' };
}

function eigenResult(A) {
  const eigs = math.eigs(A);
  const values = eigs.values.toArray();
  const vectors = eigs.vectors.toArray();
  return { type: 'eigen', data: { values, vectors }, formula: 'Av = λv, where λ is an eigenvalue and v is the corresponding eigenvector.' };
}

function luResult(A) {
  const n = A.length;
  const L = Array.from({ length: n }, (_, i) => new Array(n).fill(0));
  const U = Array.from({ length: n }, () => new Array(n).fill(0));
  const P = Array.from({ length: n }, (_, i) => { const row = new Array(n).fill(0); row[i] = 1; return row; });
  const AA = A.map(r => [...r]);
  for (let k = 0; k < n; k++) {
    let maxRow = k;
    for (let i = k + 1; i < n; i++)
      if (Math.abs(AA[i][k]) > Math.abs(AA[maxRow][k])) maxRow = i;
    if (maxRow !== k) {
      [AA[k], AA[maxRow]] = [AA[maxRow], AA[k]];
      [P[k], P[maxRow]] = [P[maxRow], P[k]];
    }
    U[k][k] = AA[k][k];
    for (let j = k; j < n; j++)
      for (let s = 0; s < k; s++) U[k][j] = AA[k][j] - L[k][s] * U[s][j];
    for (let i = k + 1; i < n; i++) {
      L[i][k] = AA[i][k];
      for (let s = 0; s < k; s++) L[i][k] -= L[i][s] * U[s][k];
      L[i][k] /= U[k][k];
    }
  }
  for (let i = 0; i < n; i++) L[i][i] = 1;
  return { type: 'decomp', data: { parts: [ { label: 'L (lower)', matrix: L }, { label: 'U (upper)', matrix: U }, { label: 'P (permutation)', matrix: P } ]}, formula: 'PA = LU, where L is lower-triangular (1s on diagonal), U is upper-triangular, P is the permutation matrix.' };
}

function qrResult(A) {
  const m = A.length, n = A[0].length;
  const Q = Array.from({ length: m }, () => new Array(Math.min(m, n)).fill(0));
  const R = Array.from({ length: Math.min(m, n) }, () => new Array(n).fill(0));
  for (let k = 0; k < Math.min(m, n); k++) {
    const v = A.map(row => row[k]);
    for (let j = 0; j < k; j++) {
      let dot = 0;
      for (let i = 0; i < m; i++) dot += Q[i][j] * v[i];
      R[j][k] = dot;
      for (let i = 0; i < m; i++) v[i] -= dot * Q[i][j];
    }
    let norm = Math.sqrt(v.reduce((s, x) => s + x * x, 0));
    R[k][k] = norm;
    if (norm < 1e-12) norm = 1;
    for (let i = 0; i < m; i++) Q[i][k] = v[i] / norm;
  }
  return { type: 'decomp', data: { parts: [ { label: 'Q (orthogonal)', matrix: Q }, { label: 'R (upper-triangular)', matrix: R } ]}, formula: 'A = QR, where Q has orthonormal columns and R is upper-triangular. Computed via Gram-Schmidt.' };
}

function svdResult(A) {
  const svd = numeric.svd(A);
  const S = svd.S, U = svd.U, V = svd.V;
  const m = A.length, n = A[0].length;
  const Sigma = Array.from({ length: m }, () => new Array(n).fill(0));
  for (let i = 0; i < Math.min(m, n); i++) Sigma[i][i] = S[i];
  return { type: 'decomp', data: { parts: [ { label: 'U (left singular vectors)', matrix: U }, { label: 'Σ (singular values)', matrix: Sigma }, { label: 'V (right singular vectors)', matrix: V } ]}, formula: 'A = UΣVᵀ, where U and V are orthogonal and Σ is diagonal with non-negative singular values.' };
}

function cholResult(A) {
  const n = A.length;
  for (let i = 0; i < n; i++)
    for (let j = 0; j < n; j++)
      if (Math.abs(A[i][j] - A[j][i]) > 1e-9)
        throw new Error('Matrix is not symmetric. Cholesky requires a symmetric matrix.');
  const L = Array.from({ length: n }, () => new Array(n).fill(0));
  for (let i = 0; i < n; i++) {
    for (let j = 0; j <= i; j++) {
      let sum = 0;
      for (let k = 0; k < j; k++) sum += L[i][k] * L[j][k];
      if (i === j) {
        const val = A[i][i] - sum;
        if (val <= 0) throw new Error('Matrix is not positive-definite. Cholesky requires a symmetric positive-definite matrix.');
        L[i][j] = Math.sqrt(val);
      } else {
        L[i][j] = (A[i][j] - sum) / L[j][j];
      }
    }
  }
  const Lt = math.transpose(L);
  return { type: 'decomp', data: { parts: [ { label: 'L (lower)', matrix: L }, { label: 'Lᵀ (upper)', matrix: Lt } ]}, formula: 'A = LLᵀ, where L is lower-triangular with positive diagonal. Requires symmetric positive-definite A.' };
}

function matrixResult(matrix, label, formula) {
  return { type: 'matrix', data: { matrix, label }, formula };
}
function scalarResult(value, label, formula) {
  return { type: 'scalar', data: { value, label }, formula };
}

// ═══════════════════════════════════════════════════════════════
// RESULT RENDERING
// ═══════════════════════════════════════════════════════════════
function renderResult(result) {
  const el = document.getElementById('resultDisplay');
  state.precision = +document.getElementById('precision').value;
  switch (result.type) {
    case 'matrix': el.innerHTML = renderMatrix(result.data.matrix, result.data.label); break;
    case 'scalar': el.innerHTML = renderScalar(result.data.value, result.data.label); break;
    case 'decomp': el.innerHTML = result.data.parts.map(p => `<div class="decomp-block"><h4>${p.label}</h4>${renderMatrix(p.matrix, '')}</div>`).join(''); break;
    case 'eigen':  el.innerHTML = renderEigen(result.data); break;
    case 'ortho':  el.innerHTML = renderOrtho(result.data); break;
  }
}

function renderMatrix(mat, label) {
  if (!mat || !mat.length) return '<span style="color:var(--ink-faint)">No matrix</span>';
  const rows = mat.length, cols = mat[0].length;
  let html = label ? `<span class="result-label">${label} =</span>` : '';
  html += '<div class="result-matrix"><table>';
  for (let i = 0; i < rows; i++) {
    html += '<tr>';
    for (let j = 0; j < cols; j++) {
      html += `<td>${formatVal(mat[i][j])}</td>`;
    }
    html += '</tr>';
  }
  html += '</table></div>';
  return html;
}

function renderScalar(val, label) {
  return `<div><span class="result-label">${label} =</span><span class="result-scalar">${formatVal(val)}</span></div>`;
}

function renderEigen(data) {
  const { values, vectors } = data;
  let html = '<div class="decomp-block"><h4>Eigenvalues (λ)</h4>';
  html += '<div style="display:flex;gap:12px;flex-wrap:wrap;">';
  values.forEach((v, i) => {
    html += `<div style="padding:6px 12px;background:var(--paper);border-radius:6px;border-left:3px solid var(--accent);"><span style="font-family:'Caveat',cursive;font-size:1.1rem;color:var(--accent);">λ${subscript(i+1)}</span><span style="font-family:'Inter',sans-serif;font-size:1rem;margin-left:6px;">${formatVal(v)}</span></div>`;
  });
  html += '</div></div>';
  html += '<div class="decomp-block"><h4>Eigenvectors (columns of V)</h4>';
  html += renderMatrix(vectors, 'V');
  html += '</div>';
  return html;
}

function renderOrtho(data) {
  const { isOrtho, AtA } = data;
  const verdict = isOrtho
    ? '<div style="color:var(--green);font-family:\'Caveat\',cursive;font-size:1.5rem;padding:8px 0;">✓ A is orthogonal — AᵀA = I (within tolerance 10⁻⁹)</div>'
    : '<div style="color:var(--red);font-family:\'Caveat\',cursive;font-size:1.5rem;padding:8px 0;">✗ A is NOT orthogonal — AᵀA ≠ I</div>';
  return verdict + '<div class="decomp-block"><h4>Proof: AᵀA</h4>' + renderMatrix(AtA, '') + '</div>';
}

function subscript(n) {
  const subs = '₀₁₂₃₄₅₆₇₈₉';
  return String(n).split('').map(d => subs[+d]).join('');
}

function formatVal(v) {
  if (typeof v !== 'number' || isNaN(v)) return String(v);
  if (state.format === 'fraction') {
    return toFraction(v);
  }
  if (Number.isInteger(v)) return v.toString();
  return v.toFixed(state.precision);
}

function toFraction(num, maxDenom = 10000) {
  if (Number.isInteger(num)) return num.toString();
  const sign = num < 0 ? '-' : '';
  const abs = Math.abs(num);
  let bestN = 0, bestD = 1, bestErr = abs;
  for (let d = 1; d <= maxDenom; d++) {
    const n = Math.round(abs * d);
    const err = Math.abs(abs - n / d);
    if (err < bestErr) { bestErr = err; bestN = n; bestD = d; }
  }
  if (bestErr > 1e-9) return num.toFixed(state.precision);
  if (bestD === 1) return `${sign}${bestN}`;
  return `${sign}${bestN}/${bestD}`;
}

// ═══════════════════════════════════════════════════════════════
// FORMAT / COPY / SEND
// ═══════════════════════════════════════════════════════════════
function setFormat(fmt) {
  state.format = fmt;
  document.querySelectorAll('.format-toggle button').forEach(b => {
    b.classList.toggle('active', b.textContent.toLowerCase() === fmt);
  });
  document.getElementById('prec-control').style.visibility = (fmt === 'fraction') ? 'hidden' : 'visible';
  rerenderResult();
}

function rerenderResult() {
  if (state.lastResult) {
    renderResult({ type: state.lastResultType, data: state.lastResult });
  }
}

function copyResult(format) {
  if (!state.lastResult) return;
  let text = '';
  const r = state.lastResult;
  if (state.lastResultType === 'matrix') {
    text = matrixToText(r.matrix, format);
  } else if (state.lastResultType === 'scalar') {
    text = formatVal(r.value);
  } else if (state.lastResultType === 'decomp') {
    text = r.parts.map(p => `% ${p.label}\n` + matrixToText(p.matrix, format)).join('\n\n');
  } else if (state.lastResultType === 'eigen') {
    text = '% Eigenvalues\n' + r.values.map(v => formatVal(v)).join(', ') + '\n\n% Eigenvectors\n' + matrixToText(r.vectors, format);
  } else if (state.lastResultType === 'ortho') {
    text = `Is orthogonal: ${r.isOrtho}\n\nAᵀA =\n` + matrixToText(r.AtA, format);
  }
  navigator.clipboard.writeText(text).then(() => showToast('Copied ' + format.toUpperCase()));
}

function matrixToText(mat, format) {
  if (format === 'latex') {
    const rows = mat.map(r => r.map(v => formatVal(v)).join(' & ')).join(' \\\n');
    return `\\begin{bmatrix}\n${rows}\n\\end{bmatrix}`;
  }
  return mat.map(r => r.map(v => formatVal(v)).join(',')).join('\n');
}

function sendToA() {
  if (!state.lastResult) return;
  let mat = null;
  if (state.lastResultType === 'matrix') mat = state.lastResult.matrix;
  else if (state.lastResultType === 'decomp') mat = state.lastResult.parts[0].matrix;
  else if (state.lastResultType === 'eigen') mat = state.lastResult.vectors;
  else if (state.lastResultType === 'ortho') mat = state.lastResult.AtA;
  if (!mat) { showToast('No matrix result to send'); return; }
  const rows = mat.length, cols = mat[0].length;
  state.rowsA = Math.min(rows, MAX_DIM);
  state.colsA = Math.min(cols, MAX_DIM);
  document.getElementById('rowsA-val').textContent = state.rowsA;
  document.getElementById('colsA-val').textContent = state.colsA;
  renderGrid('A');
  const inputs = document.querySelectorAll('input[data-mat="A"]');
  inputs.forEach(inp => {
    const r = +inp.dataset.r, c = +inp.dataset.c;
    inp.value = (mat[r] && mat[r][c] !== undefined) ? formatVal(mat[r][c]) : '0';
  });
  showToast('Result sent to Matrix A');
}

// ═══════════════════════════════════════════════════════════════
// FORMULA DISPLAY
// ═══════════════════════════════════════════════════════════════
function renderFormula(op, result) {
  const body = document.getElementById('formulaBody');
  let html = `<p><strong>Operation:</strong> ${op.desc}</p>`;
  if (result.formula) html += `<p><strong>Formula:</strong> ${result.formula}</p>`;
  const A = readMatrixFromGrid('A');
  if (A) {
    const rowsA = A.length, colsA = A[0].length;
    html += `<p><strong>Matrix A:</strong> ${rowsA}×${colsA}`;
    if (rowsA === colsA) {
      const det = math.det(A);
      html += ` · det(A) = ${formatVal(det)}`;
      if (Math.abs(det) < 1e-10) html += ` <span style="color:var(--red);">⚠ singular</span>`;
    }
    html += `</p>`;
    if (op.needsB) {
      const B = readMatrixFromGrid('B');
      if (B) html += `<p><strong>Matrix B:</strong> ${B.length}×${B[0].length}</p>`;
    }
  }
  if (op.id === 'orthogonal' && result.data) {
    html += `<p><strong>Check:</strong> AᵀA computed and compared against I with tolerance 10⁻⁹.</p>`;
  }
  body.innerHTML = html;
  if (window.renderMathInElement) {
    renderMathInElement(body, {
      delimiters: [ { left: '$$', right: '$$', display: true }, { left: '$', right: '$', display: false } ],
      throwOnError: false
    });
  }
}

function onInputChange() { }

function showToast(msg) {
  const t = document.getElementById('toast');
  t.textContent = msg;
  t.classList.add('show');
  clearTimeout(window._toastT);
  window._toastT = setTimeout(() => t.classList.remove('show'), 2000);
}

document.querySelectorAll('.cat-tab').forEach(t => {
  t.addEventListener('click', () => setCategory(t.dataset.cat));
});

function init() {
  renderGrid('A');
  renderGrid('B');
  const sampleA = [[2, 1, 0], [1, 3, 1], [0, 1, 2]];
  const aInputs = document.querySelectorAll('input[data-mat="A"]');
  aInputs.forEach(inp => {
    const r = +inp.dataset.r, c = +inp.dataset.c;
    inp.value = sampleA[r][c];
  });
  preset('B', 'identity');
  renderOps();
}
init();
