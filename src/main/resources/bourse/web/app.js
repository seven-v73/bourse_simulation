// Cotalis — interface web. Aucune dépendance : fonctionne sur le réseau local, même sans Internet.

// ------------------------------------------------------------------ outils

const $ = (sel, racine = document) => racine.querySelector(sel);
const $$ = (sel, racine = document) => [...racine.querySelectorAll(sel)];
const app = $('#app');

const ICONES = {
  portefeuille: '<rect x="3" y="6" width="18" height="14" rx="2.5"/><path d="M3 10h18"/><path d="M7 6V4.5A1.5 1.5 0 0 1 8.5 3h7A1.5 1.5 0 0 1 17 4.5V6"/><circle cx="16.5" cy="15" r="1.2"/>',
  marche: '<path d="M3 17l6-6 4 4 8-8"/><path d="M14 7h7v7"/>',
  historique: '<circle cx="12" cy="12" r="9"/><path d="M12 7v5l3 2"/>',
  sortie: '<path d="M9 21H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h4"/><path d="M16 17l5-5-5-5"/><path d="M21 12H9"/>',
  soleil: '<circle cx="12" cy="12" r="4"/><path d="M12 2v2M12 20v2M4.9 4.9l1.4 1.4M17.7 17.7l1.4 1.4M2 12h2M20 12h2M4.9 19.1l1.4-1.4M17.7 6.3l1.4-1.4"/>',
  lune: '<path d="M21 12.8A9 9 0 1 1 11.2 3a7 7 0 0 0 9.8 9.8z"/>',
  recherche: '<circle cx="11" cy="11" r="7"/><path d="M21 21l-4.3-4.3"/>',
  plus: '<path d="M12 5v14M5 12h14"/>',
  depot: '<path d="M12 3v12M7 10l5 5 5-5"/><path d="M5 21h14"/>',
  retrait: '<path d="M12 21V9M7 14l5-5 5 5"/><path d="M5 3h14"/>',
  fermer: '<path d="M18 6L6 18M6 6l12 12"/>',
  direct: '<circle cx="12" cy="12" r="2"/><path d="M16.2 7.8a6 6 0 0 1 0 8.4M7.8 16.2a6 6 0 0 1 0-8.4M19.1 4.9a10 10 0 0 1 0 14.2M4.9 19.1a10 10 0 0 1 0-14.2"/>',
  fleche: '<path d="M5 12h14M13 6l6 6-6 6"/>',
  utilisateur: '<circle cx="12" cy="8" r="4"/><path d="M4 21a8 8 0 0 1 16 0"/>',
  cadenas: '<rect x="4" y="11" width="16" height="10" rx="2"/><path d="M8 11V7a4 4 0 0 1 8 0v4"/>',
  badge: '<path d="M4 7h16M4 12h16M4 17h10"/>',
  ordres: '<path d="M9 5h11M9 12h11M9 19h11"/><path d="M4 5h.01M4 12h.01M4 19h.01"/>',
  sablier: '<path d="M6 3h12M6 21h12M7 3v3a5 5 0 0 0 10 0V3M7 21v-3a5 5 0 0 1 10 0v3"/>',
};
const ico = (nom) => `<svg class="ico" viewBox="0 0 24 24" aria-hidden="true">${ICONES[nom]}</svg>`;
const EMBLEME = '<svg viewBox="93 93 326 326" aria-hidden="true"><path class="bas" d="M119 419L393 419L393 145Z"/><path class="haut" d="M119 367L119 93L393 93Z"/></svg>';
const PALETTE = ['#3B82F6', '#22C55E', '#F59E0B', '#06B6D4', '#A855F7', '#EF4444', '#14B8A6', '#EAB308', '#EC4899', '#64748B'];

const esc = (s) => String(s ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
const euros = new Intl.NumberFormat('fr-FR', { style: 'currency', currency: 'EUR' });
const eurosRonds = new Intl.NumberFormat('fr-FR', { style: 'currency', currency: 'EUR', maximumFractionDigits: 0 });
const entier = new Intl.NumberFormat('fr-FR');
const eur = (v) => euros.format(v ?? 0);
const eurSigne = (v) => (v > 0.004 ? '+' : '') + euros.format(v ?? 0);
const pct = (v) => `${v > 0.004 ? '+' : ''}${(v ?? 0).toFixed(2).replace('.', ',')} %`;
const sens = (v) => (v > 0.0001 ? 'hausse' : v < -0.0001 ? 'baisse' : '');
const fleche = (v) => (v > 0.0001 ? '▲ ' : v < -0.0001 ? '▼ ' : '');
const badge = (v) => `<span class="badge ${sens(v) || 'neutre'}">${fleche(v)}${pct(v)}</span>`;
const estObligation = (t) => (t?.type || '').startsWith('Oblig');
const mobile = () => matchMedia('(max-width: 1099px)').matches;

// ------------------------------------------------------------------ état

const S = {
  jeton: localStorage.getItem('cotalis.jeton'),
  banque: localStorage.getItem('cotalis.banque'),
  titulaire: localStorage.getItem('cotalis.titulaire'),
  info: null,
  titres: [],
  parCode: new Map(),
  avant: new Map(),
  histo: {},
  compte: null,
  vue: null,
  selection: null,
  sensOrdre: 'ACHAT',
  typeOrdre: 'MARCHE',
  ordresConnus: null,
  annulesIci: new Set(),
  evolution: null,
  filtre: 'tous',
  recherche: '',
  inscription: false,
  flux: null,
  fluxJeton: undefined,
  enDirect: false,
};

async function api(chemin, donnees) {
  const options = { headers: {} };
  if (S.jeton) options.headers.Authorization = 'Bearer ' + S.jeton;
  if (donnees) {
    options.method = 'POST';
    options.body = new URLSearchParams(donnees);
  }
  let r;
  try {
    r = await fetch('/api/' + chemin, options);
  } catch {
    throw new Error('Serveur injoignable : vérifiez que vous êtes sur le même réseau.');
  }
  const json = await r.json().catch(() => ({}));
  if (r.status === 401 && S.jeton) {
    finSession('Votre session a expiré : reconnectez-vous.');
    throw new Error(json.erreur || 'Session expirée.');
  }
  if (!r.ok) throw new Error(json.erreur || `Erreur ${r.status}`);
  return json;
}

// ------------------------------------------------------------------ flux en direct

function assurerFlux() {
  if (S.flux && S.fluxJeton === S.jeton) return;
  if (S.flux) S.flux.close();
  S.fluxJeton = S.jeton;
  const es = new EventSource('/api/flux' + (S.jeton ? '?jeton=' + encodeURIComponent(S.jeton) : ''));
  S.flux = es;
  es.addEventListener('cours', (e) => recevoirCours(JSON.parse(e.data)));
  es.addEventListener('compte', (e) => {
    S.compte = JSON.parse(e.data);
    majCompte();
  });
  es.onopen = () => statut(true);
  es.onerror = () => statut(false);
}

function statut(actif) {
  S.enDirect = actif;
  $$('.direct').forEach((el) => {
    el.classList.toggle('actif', actif);
    el.lastChild.textContent = actif ? 'En direct' : 'Reconnexion…';
  });
}
const pastilleDirect = () => `<span class="direct ${S.enDirect ? 'actif' : ''}"><i></i>${S.enDirect ? 'En direct' : 'Connexion…'}</span>`;

function recevoirCours(liste) {
  for (const t of liste) {
    const ancien = S.parCode.get(t.code);
    S.avant.set(t.code, ancien ? ancien.cours : t.cours);
    S.parCode.set(t.code, t);
    const h = (S.histo[t.code] ||= []);
    if (h[h.length - 1] !== t.cours) h.push(t.cours);
    if (h.length > 300) h.splice(0, h.length - 300);
  }
  S.titres = liste;
  majCours();
}

function flashClasse(code) {
  const t = S.parCode.get(code);
  const a = S.avant.get(code);
  if (!t || a === undefined || a === t.cours) return '';
  return t.cours > a ? 'flash-hausse' : 'flash-baisse';
}

// ------------------------------------------------------------------ graphiques

function spark(points, l = 110, h = 34) {
  const p = (points || []).slice(-60);
  if (p.length < 2) return `<svg class="spark" viewBox="0 0 ${l} ${h}"></svg>`;
  const min = Math.min(...p), max = Math.max(...p), e = max - min || 1;
  const pts = p.map((v, i) => `${(i / (p.length - 1)) * l},${h - 3 - ((v - min) / e) * (h - 6)}`).join(' ');
  const c = p[p.length - 1] >= p[0] ? 'var(--hausse)' : 'var(--baisse)';
  return `<svg class="spark" viewBox="0 0 ${l} ${h}" preserveAspectRatio="none"><polyline points="${pts}" fill="none" stroke="${c}" stroke-width="1.8" stroke-linejoin="round" stroke-linecap="round" vector-effect="non-scaling-stroke"/></svg>`;
}

let idGraphique = 0;
function dessinerGraphique(conteneur, points, options = {}) {
  if (!conteneur) return;
  const w = conteneur.clientWidth || 360;
  const h = conteneur.clientHeight || 190;
  if (!points || points.length < 2) {
    conteneur.innerHTML = '<div class="vide">Historique en cours de constitution…</div>';
    return;
  }
  const min = Math.min(...points), max = Math.max(...points);
  const marge = (max - min) * 0.15 || max * 0.01;
  const bas = min - marge, haut = max + marge;
  const n = options.remplirLargeur ? points.length : Math.max(points.length, 60);
  const droite = options.droite || 58;
  const etiquette = options.etiquette || ((v) => v.toFixed(2).replace('.', ','));
  const x = (i) => ((i + n - points.length) / (n - 1)) * (w - droite);
  const y = (v) => 10 + ((haut - v) / (haut - bas)) * (h - 20);
  const hausse = points[points.length - 1] >= points[0];
  const c = hausse ? 'var(--hausse)' : 'var(--baisse)';
  const id = 'g' + ++idGraphique;
  const ligne = points.map((v, i) => `${i ? 'L' : 'M'}${x(i).toFixed(1)} ${y(v).toFixed(1)}`).join('');
  const aire = `${ligne}L${x(points.length - 1).toFixed(1)} ${h}L${x(0).toFixed(1)} ${h}Z`;
  let grille = '';
  for (let k = 0; k <= 3; k++) {
    const v = bas + ((haut - bas) * k) / 3;
    const yy = y(v).toFixed(1);
    grille += `<line x1="0" x2="${w - droite}" y1="${yy}" y2="${yy}" stroke="var(--bordure)" stroke-dasharray="3 4"/>`
      + `<text x="${w - droite + 8}" y="${yy}" dy="4" font-size="11" fill="var(--discret)">${esc(etiquette(v))}</text>`;
  }
  const dx = x(points.length - 1), dy = y(points[points.length - 1]);
  conteneur.innerHTML = `<svg viewBox="0 0 ${w} ${h}">
      <defs><linearGradient id="${id}" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="${hausse ? 'var(--hausse)' : 'var(--baisse)'}" stop-opacity=".28"/><stop offset="1" stop-color="${hausse ? 'var(--hausse)' : 'var(--baisse)'}" stop-opacity="0"/></linearGradient></defs>
      ${grille}
      <path d="${aire}" fill="url(#${id})"/>
      <path d="${ligne}" fill="none" stroke="${c}" stroke-width="2" stroke-linejoin="round"/>
      <line class="viseur" x1="0" x2="0" y1="0" y2="${h}" stroke="var(--discret)" stroke-dasharray="3 3" visibility="hidden"/>
      <circle class="point" r="4" fill="${c}" visibility="hidden"/>
      <circle cx="${dx}" cy="${dy}" r="3.5" fill="${c}"/>
    </svg><div class="bulle cache"></div>`;
  conteneur._g = { points, x, y, w, n, droite, bulle: options.bulle };
  if (!conteneur._ecoute) {
    conteneur._ecoute = true;
    const montrer = (ev) => {
      const g = conteneur._g;
      if (!g) return;
      const r = conteneur.getBoundingClientRect();
      const px = ((ev.clientX - r.left) / r.width) * g.w;
      const i = Math.round((px / (g.w - g.droite)) * (g.n - 1)) - (g.n - g.points.length);
      const j = Math.max(0, Math.min(g.points.length - 1, i));
      const xx = g.x(j), yy = g.y(g.points[j]);
      const svg = $('svg', conteneur), bulle = $('.bulle', conteneur);
      $('.viseur', svg).setAttribute('x1', xx);
      $('.viseur', svg).setAttribute('x2', xx);
      $('.viseur', svg).setAttribute('visibility', 'visible');
      $('.point', svg).setAttribute('cx', xx);
      $('.point', svg).setAttribute('cy', yy);
      $('.point', svg).setAttribute('visibility', 'visible');
      bulle.textContent = g.bulle ? g.bulle(j) : eur(g.points[j]);
      bulle.style.left = `${(xx / g.w) * 100}%`;
      bulle.classList.remove('cache');
    };
    conteneur.addEventListener('pointermove', montrer);
    conteneur.addEventListener('pointerleave', () => {
      const svg = $('svg', conteneur);
      if (!svg) return;
      $('.viseur', svg)?.setAttribute('visibility', 'hidden');
      $('.point', svg)?.setAttribute('visibility', 'hidden');
      $('.bulle', conteneur)?.classList.add('cache');
    });
  }
}

function donut(parts) {
  const total = parts.reduce((s, p) => s + p.valeur, 0) || 1;
  const r = 52, c = 2 * Math.PI * r;
  let decalage = 0;
  const arcs = parts.map((p) => {
    const l = (p.valeur / total) * c;
    const arc = `<circle r="${r}" cx="75" cy="75" fill="none" stroke="${p.couleur}" stroke-width="20" stroke-dasharray="${Math.max(0, l - 2)} ${c}" stroke-dashoffset="${-decalage}" transform="rotate(-90 75 75)"/>`;
    decalage += l;
    return arc;
  }).join('');
  return `<svg viewBox="0 0 150 150"><circle r="${r}" cx="75" cy="75" fill="none" stroke="var(--surface-2)" stroke-width="20"/>${arcs}
    <text x="75" y="72" text-anchor="middle" font-size="22" font-weight="700" fill="var(--texte)">${parts.length - 1}</text>
    <text x="75" y="91" text-anchor="middle" font-size="11" fill="var(--discret)">ligne${parts.length - 1 > 1 ? 's' : ''}</text></svg>`;
}

// ------------------------------------------------------------------ notifications et dialogues

function toast(titre, texte = '', type = 'info') {
  const el = document.createElement('div');
  el.className = `toast ${type}`;
  el.innerHTML = `<div><strong>${esc(titre)}</strong>${texte ? `<span>${esc(texte)}</span>` : ''}</div>`;
  $('#toasts').append(el);
  setTimeout(() => {
    el.classList.add('sortie');
    setTimeout(() => el.remove(), 300);
  }, type === 'erreur' ? 5000 : 3500);
}

function dialogue({ titre, libelle, type = 'text', mode, placeholder = '', valider, action }) {
  const d = document.createElement('dialog');
  d.innerHTML = `<form method="dialog">
      <h2>${esc(titre)}</h2>
      <label class="champ"><span>${esc(libelle)}</span><div class="saisie"><input name="valeur" type="${type}" ${mode ? `inputmode="${mode}"` : ''} placeholder="${esc(placeholder)}" required autocomplete="off"></div></label>
      <p class="erreur-form cache"></p>
      <div class="boutons"><button type="button" class="btn" value="annuler">Annuler</button><button class="btn principal">${esc(valider)}</button></div>
    </form>`;
  document.body.append(d);
  const form = $('form', d), erreur = $('.erreur-form', d), bouton = $('.btn.principal', d);
  $('[value=annuler]', d).onclick = () => d.close();
  d.addEventListener('close', () => d.remove());
  form.addEventListener('submit', async (e) => {
    e.preventDefault();
    bouton.disabled = true;
    try {
      await action(form.valeur.value.trim());
      d.close();
    } catch (ex) {
      erreur.textContent = ex.message;
      erreur.classList.remove('cache');
      form.classList.remove('secoue');
      void form.offsetWidth;
      form.classList.add('secoue');
    } finally {
      bouton.disabled = false;
    }
  });
  d.showModal();
  form.valeur.focus();
}

function basculerTheme() {
  const t = document.documentElement.dataset.theme === 'dark' ? 'light' : 'dark';
  document.documentElement.dataset.theme = t;
  localStorage.setItem('cotalis.theme', t);
  $$('[data-action=theme]').forEach((b) => (b.innerHTML = ico(t === 'dark' ? 'soleil' : 'lune') + (b.dataset.libelle ? `<span>${b.dataset.libelle}</span>` : '')));
  // Les graphiques reprennent leurs couleurs via les variables CSS : on les redessine pour les dégradés.
  majCours();
}
const iconeTheme = () => ico(document.documentElement.dataset.theme === 'dark' ? 'soleil' : 'lune');

// ------------------------------------------------------------------ routage

function route() {
  const [vue, arg] = location.hash.replace(/^#\/?/, '').split('/');
  if (vue === 'direct') return afficherDirect(arg);
  if (!S.jeton) return afficherConnexion();
  const v = vue === 'historique' ? 'ordres' : vue; // anciens favoris
  afficherApp(['portefeuille', 'marche', 'ordres'].includes(v) ? v : 'portefeuille', arg && decodeURIComponent(arg));
}
addEventListener('hashchange', route);

async function chargerInfo() {
  if (!S.info) S.info = await api('info');
  return S.info;
}

async function chargerMarche() {
  const [histo, titres] = await Promise.all([api('historiques'), api('titres')]);
  for (const [code, points] of Object.entries(histo)) S.histo[code] = points.slice(-300);
  recevoirCours(titres);
}

// ------------------------------------------------------------------ connexion et inscription

const DEMO = [['alice', 'BanqueAlpha'], ['bob', 'BanqueAlpha'], ['claire', 'CreditNord']];

async function afficherConnexion() {
  S.vue = 'connexion';
  app.innerHTML = `<div class="accueil"><div class="boite">
      <div class="marque">${EMBLEME}<span>Cotalis</span></div>
      <p class="slogan">Simulation boursière · sur tous vos appareils</p>
      <form class="carte" id="form" novalidate>
        <h1 id="titre-form">Connexion</h1>
        <div class="banques" role="radiogroup" aria-label="Banque" id="banques"><div class="discret">Chargement des banques…</div></div>
        <label class="champ cache" id="champ-nom"><span>Nom complet</span><div class="saisie">${ico('utilisateur')}<input name="nom" autocomplete="name" placeholder="Prénom Nom"></div></label>
        <label class="champ"><span>Identifiant</span><div class="saisie">${ico('utilisateur')}<input name="identifiant" autocomplete="username" autocapitalize="none" spellcheck="false" placeholder="alice"></div></label>
        <label class="champ"><span>Mot de passe</span><div class="saisie">${ico('cadenas')}<input name="motDePasse" type="password" autocomplete="current-password" placeholder="••••••"></div></label>
        <p class="erreur-form cache" id="erreur"></p>
        <button class="btn principal plein" id="valider">Se connecter</button>
        <div class="demo" id="demo">Comptes de démo :${DEMO.map(([n]) => ` <button type="button" class="puce" data-demo="${n}">${n}</button>`).join('')}</div>
        <p class="bascule"><span id="texte-bascule">Pas encore de compte ?</span> <button type="button" id="basculer">Ouvrir un compte</button></p>
      </form>
      <a class="lien-direct" href="#/direct">${ico('direct')} Voir le marché en direct ${ico('fleche')}</a>
    </div></div>`;
  const form = $('#form');
  try {
    const info = await chargerInfo();
    $('#banques').innerHTML = info.banques.map((b, i) => `<label><input type="radio" name="banque" value="${esc(b.nom)}" ${i === 0 ? 'checked' : ''}>
        <strong>${esc(b.nom)}</strong><small>courtage ${(b.taux * 100).toFixed(2).replace('.', ',')} % · min ${eur(b.minimum)}</small></label>`).join('');
  } catch (e) {
    $('#banques').innerHTML = `<p class="erreur-form">${esc(e.message)}</p>`;
  }
  const appliquerMode = () => {
    const ins = S.inscription;
    $('#titre-form').textContent = ins ? 'Ouvrir un compte' : 'Connexion';
    $('#champ-nom').classList.toggle('cache', !ins);
    $('#demo').classList.toggle('cache', ins);
    $('#valider').textContent = ins ? `Ouvrir mon compte · ${eurosRonds.format(S.info?.depotBienvenue ?? 10000)} offerts` : 'Se connecter';
    $('#texte-bascule').textContent = ins ? 'Déjà client ?' : 'Pas encore de compte ?';
    $('#basculer').textContent = ins ? 'Se connecter' : 'Ouvrir un compte';
    form.motDePasse.autocomplete = ins ? 'new-password' : 'current-password';
    form.motDePasse.placeholder = ins ? '6 caractères au moins' : '••••••';
    $('#erreur').classList.add('cache');
  };
  $('#basculer').onclick = () => {
    S.inscription = !S.inscription;
    appliquerMode();
  };
  appliquerMode();
  $$('[data-demo]').forEach((b) => (b.onclick = () => {
    const [id, banque] = DEMO.find(([n]) => n === b.dataset.demo);
    const radio = $(`input[name=banque][value="${banque}"]`);
    if (radio) radio.checked = true;
    form.identifiant.value = id;
    form.motDePasse.value = id;
    form.requestSubmit();
  }));
  form.addEventListener('submit', async (e) => {
    e.preventDefault();
    const bouton = $('#valider');
    const donnees = {
      banque: form.banque?.value || '',
      identifiant: form.identifiant.value.trim(),
      motDePasse: form.motDePasse.value,
    };
    if (S.inscription) donnees.nom = form.nom.value.trim();
    const err = $('#erreur');
    if (S.inscription && donnees.motDePasse.length < 6) {
      err.textContent = 'Choisissez un mot de passe de 6 caractères au moins.';
      err.classList.remove('cache');
      form.motDePasse.focus();
      return;
    }
    bouton.disabled = true;
    try {
      const r = await api(S.inscription ? 'inscription' : 'connexion', donnees);
      ouvrirSession(r);
      if (S.inscription) toast('Compte ouvert', `Bienvenue ${r.titulaire} ! ${eurosRonds.format(S.info.depotBienvenue)} ont été crédités.`, 'succes');
      S.inscription = false;
      location.hash = '#/portefeuille';
    } catch (ex) {
      const err = $('#erreur');
      err.textContent = ex.message;
      err.classList.remove('cache');
      form.classList.remove('secoue');
      void form.offsetWidth;
      form.classList.add('secoue');
    } finally {
      bouton.disabled = false;
    }
  });
}

function ouvrirSession(r) {
  S.jeton = r.jeton;
  S.banque = r.banque;
  S.titulaire = r.titulaire;
  localStorage.setItem('cotalis.jeton', r.jeton);
  localStorage.setItem('cotalis.banque', r.banque);
  localStorage.setItem('cotalis.titulaire', r.titulaire);
  S.compte = null;
}

function finSession(message) {
  S.jeton = null;
  S.compte = null;
  S.ordresConnus = null;
  S.evolution = null;
  ['jeton', 'banque', 'titulaire'].forEach((k) => localStorage.removeItem('cotalis.' + k));
  if (S.flux) S.flux.close();
  S.flux = null;
  if (message) toast('Déconnecté', message, 'info');
  if (location.hash && location.hash !== '#/') location.hash = '#/';
  else route();
}

// ------------------------------------------------------------------ coque de l'espace client

function afficherApp(vue, arg) {
  if (!$('.coque')) {
    const nav = (cle, libelle, icone) => `<a href="#/${cle}" data-vue="${cle}">${ico(icone)}<span>${libelle}</span></a>`;
    const liens = nav('portefeuille', 'Portefeuille', 'portefeuille') + nav('marche', 'Marché', 'marche') + nav('ordres', 'Ordres', 'ordres');
    app.innerHTML = `<div class="coque">
        <aside class="laterale">
          <div class="marque">${EMBLEME}<span>Cotalis<small>${esc(S.banque)} · Espace client</small></span></div>
          <nav>${liens}<a href="#/direct">${ico('direct')}<span>Salle de marché</span></a></nav>
          <div class="pied">
            <button class="btn fantome" data-action="theme" data-libelle="Changer de thème">${iconeTheme()}<span>Changer de thème</span></button>
            <button class="btn fantome" data-action="sortie">${ico('sortie')}<span>Se déconnecter</span></button>
          </div>
        </aside>
        <div>
          <header class="haut-mobile">
            <div class="marque">${EMBLEME}<span>Cotalis<small>${esc(S.banque)}</small></span></div>
            <div class="actions"><button class="btn icone fantome" data-action="theme" aria-label="Changer de thème">${iconeTheme()}</button>
            <button class="btn icone fantome" data-action="sortie" aria-label="Se déconnecter">${ico('sortie')}</button></div>
          </header>
          <main class="vue"></main>
        </div>
        <nav class="onglets">${liens}</nav>
      </div>`;
    $$('[data-action=theme]').forEach((b) => (b.onclick = basculerTheme));
    $$('[data-action=sortie]').forEach((b) => (b.onclick = async () => {
      try { await api('deconnexion', {}); } catch { /* session déjà close */ }
      finSession('À bientôt !');
    }));
    assurerFlux();
    chargerInfo().catch(() => {});
    chargerMarche().catch((e) => toast('Marché indisponible', e.message, 'erreur'));
    api('compte').then((c) => { S.compte = c; majCompte(); }).catch(() => {});
  }
  S.vue = vue;
  $$('[data-vue]').forEach((a) => a.setAttribute('aria-current', a.dataset.vue === vue ? 'page' : 'false'));
  const ancien = $('main.vue');
  const main = document.createElement('main');
  main.className = 'vue';
  ancien.replaceWith(main);
  scrollTo({ top: 0 });
  if (vue === 'portefeuille') vuePortefeuille(main);
  else if (vue === 'marche') vueMarche(main, arg);
  else vueOrdres(main);
}

function majCours() {
  if (S.vue === 'marche') {
    listeTitres();
    majPanneau();
  } else if (S.vue === 'direct') {
    majDirect();
  }
}

function majCompte() {
  suivreOrdres();
  if (S.vue === 'portefeuille') remplirPortefeuille();
  else if (S.vue === 'marche') majPanneau();
  else if (S.vue === 'ordres') remplirAttente();
}

// Un ordre en attente disparu sans qu'on l'ait annulé ici : exécuté ou annulé par la banque.
function suivreOrdres() {
  const ids = new Set((S.compte?.ordres || []).map((o) => o.id));
  const avant = S.ordresConnus;
  S.ordresConnus = ids;
  if (!avant) return;
  const disparus = [...avant].filter((id) => !ids.has(id) && !S.annulesIci.delete(id));
  if (!disparus.length) return;
  api('historique').then((ops) => {
    for (const id of disparus) {
      const op = ops.find((o) => o.libelle.includes(` #${id}]`) || o.libelle.startsWith(`Ordre #${id} annulé`));
      if (!op) continue;
      if (op.libelle.startsWith('Ordre #')) toast(`Ordre #${id} annulé par la banque`, op.libelle.slice(op.libelle.indexOf(':') + 1).trim(), 'erreur');
      else toast(`Ordre #${id} exécuté`, `${op.libelle.slice(op.libelle.indexOf(']') + 1).trim()} · ${eurSigne(op.montant)}`, 'succes');
    }
    if (S.vue === 'ordres') remplirOperations(ops);
  }).catch(() => {});
}

// ------------------------------------------------------------------ portefeuille

function vuePortefeuille(main) {
  const prenom = (S.titulaire || '').split(' ')[0];
  main.innerHTML = `<div class="titre-vue"><div><h1>Bonjour${prenom ? ', ' + esc(prenom) : ''}</h1><p>${esc(S.banque)} · valorisation en temps réel</p></div>${pastilleDirect()}</div>
    <section class="kpis" id="kpis"></section>
    <section class="carte evolution"><header><h2>Évolution du patrimoine</h2><span class="nb" id="evo-var"></span></header>
      <div class="graphique" id="evolution"><div class="vide">Chargement…</div></div></section>
    <div class="grille-tableau">
      <section class="carte"><header><h2>Mes positions</h2><span class="discret" id="nb-lignes"></span></header><div class="liste" id="positions"><div class="vide">Chargement…</div></div></section>
      <div style="display:grid;gap:16px">
        <section class="carte"><header><h2>Répartition</h2></header><div class="corps repartition" id="repartition"></div></section>
        <section class="carte"><header><h2>Gestion du compte</h2></header>
          <div class="corps actions-compte">
            <button class="btn" data-op="depot">${ico('depot')}Déposer</button>
            <button class="btn" data-op="retrait">${ico('retrait')}Retirer</button>
            <button class="btn" data-op="portefeuille">${ico('plus')}Portefeuille</button>
          </div></section>
      </div>
    </div>`;
  $('[data-op=depot]').onclick = () => dialogue({
    titre: 'Déposer des fonds', libelle: 'Montant (€)', mode: 'decimal', placeholder: '1 000', valider: 'Déposer',
    action: async (v) => { S.compte = await api('depot', { montant: v }); majCompte(); toast('Dépôt effectué', eur(parseFloat(v.replace(',', '.').replace(/\s/g, ''))), 'succes'); },
  });
  $('[data-op=retrait]').onclick = () => dialogue({
    titre: 'Retirer des fonds', libelle: 'Montant (€)', mode: 'decimal', placeholder: '500', valider: 'Retirer',
    action: async (v) => { S.compte = await api('retrait', { montant: v }); majCompte(); toast('Retrait effectué', eur(parseFloat(v.replace(',', '.').replace(/\s/g, ''))), 'succes'); },
  });
  $('[data-op=portefeuille]').onclick = () => dialogue({
    titre: 'Nouveau portefeuille', libelle: 'Nom', placeholder: 'PEA, Assurance vie…', valider: 'Créer',
    action: async (v) => { S.compte = await api('portefeuille', { nom: v }); majCompte(); toast('Portefeuille créé', v, 'succes'); },
  });
  remplirPortefeuille();
  chargerEvolution();
}

async function chargerEvolution() {
  if (!S.jeton) return;
  try {
    S.evolution = await api('evolution');
  } catch {
    return;
  }
  dessinerEvolution();
}

function dessinerEvolution() {
  const el = $('#evolution');
  const ev = S.evolution;
  if (!el || !ev) return;
  const v = ev.valeurs;
  if (v.length < 2) {
    el.innerHTML = '<div class="vide">La courbe se construit : un point toutes les 10 secondes.</div>';
    $('#evo-var').textContent = '';
    return;
  }
  const heure = new Intl.DateTimeFormat('fr-FR', { hour: '2-digit', minute: '2-digit', second: '2-digit' });
  dessinerGraphique(el, v, {
    etiquette: (x) => compact(x),
    bulle: (j) => `${eur(v[j])} · ${heure.format(new Date(ev.instants[j]))}`,
    droite: 70,
    remplirLargeur: true,
  });
  const d = v[v.length - 1] - v[0];
  const e = $('#evo-var');
  e.className = 'nb ' + sens(d);
  e.textContent = `${fleche(d)}${eurSigne(d)} (${pct(v[0] ? (d / v[0]) * 100 : 0)})`;
}

const compact = (x) => (Math.abs(x) >= 1e6 ? `${(x / 1e6).toFixed(2).replace('.', ',')} M€`
  : Math.abs(x) >= 1e4 ? `${(x / 1e3).toFixed(1).replace('.', ',')} k€` : eur(x));

setInterval(() => {
  if (S.vue === 'portefeuille' && S.jeton && !document.hidden) chargerEvolution();
}, 10000);

function remplirPortefeuille() {
  const c = S.compte;
  if (!c || !$('#kpis')) return;
  const lignes = c.portefeuilles.flatMap((p) => p.positions.map((l) => ({ ...l, pf: p.nom })));
  const investi = lignes.reduce((s, l) => s + l.quantite * l.prixRevient, 0);
  const pvPct = investi ? (c.plusValue / investi) * 100 : 0;
  $('#kpis').innerHTML = `
    <div class="carte kpi principal"><div class="libelle"><i style="background:var(--accent)"></i>Valeur totale</div>
      <div class="valeur nb">${eur(c.valeurTotale)}</div><div class="sous"><span class="${sens(c.plusValue)}">${eurSigne(c.plusValue)} (${pct(pvPct)})</span> latents</div></div>
    <div class="carte kpi"><div class="libelle"><i style="background:#06B6D4"></i>Liquidités</div>
      <div class="valeur nb">${eur(c.liquidites)}</div><div class="sous">${pct((c.liquidites / (c.valeurTotale || 1)) * 100).replace('+', '')} du patrimoine</div></div>
    <div class="carte kpi"><div class="libelle"><i style="background:var(--ambre)"></i>Titres</div>
      <div class="valeur nb">${eur(c.valeurTitres)}</div><div class="sous">${lignes.length} ligne${lignes.length > 1 ? 's' : ''} · ${c.portefeuilles.length} portefeuille${c.portefeuilles.length > 1 ? 's' : ''}</div></div>
    <div class="carte kpi"><div class="libelle"><i style="background:var(--hausse)"></i>Plus-value latente</div>
      <div class="valeur nb ${sens(c.plusValue)}">${eurSigne(c.plusValue)}</div><div class="sous">sur ${eur(investi)} investis</div></div>`;
  $('#nb-lignes').textContent = `${lignes.length} ligne${lignes.length > 1 ? 's' : ''}`;
  $('#positions').innerHTML = c.portefeuilles.map((p) => `
      <div class="groupe-pf"><span>${esc(p.nom)}</span><span class="nb">${eur(p.valeur)}</span></div>
      ${p.positions.length ? p.positions.map((l) => `
        <div class="ligne" data-code="${esc(l.code)}" role="link" tabindex="0">
          <div class="nom"><span class="pastille-code ${estObligation(l) ? 'obligation' : ''}">${esc(l.code)}</span>
            <div style="min-width:0"><div class="code">${esc(l.libelle)}</div><div class="lib nb">${entier.format(l.quantite)} × ${eur(l.cours)} · PRU ${eur(l.prixRevient)}</div></div></div>
          ${spark(S.histo[l.code])}
          <div class="droite"><span class="prix nb ${flashClasse(l.code)}">${eur(l.valeur)}</span><span class="badge ${sens(l.plusValue) || 'neutre'}">${eurSigne(l.plusValue)} · ${pct(l.plusValuePourcent)}</span></div>
        </div>`).join('') : '<div class="vide">Aucune ligne : passez un ordre depuis l\'onglet Marché.</div>'}`).join('');
  $$('#positions .ligne').forEach((el) => {
    el.onclick = () => (location.hash = '#/marche/' + el.dataset.code);
    el.onkeydown = (e) => e.key === 'Enter' && el.click();
  });
  // Répartition : titres agrégés tous portefeuilles confondus, plus les liquidités.
  const parCode = new Map();
  lignes.forEach((l) => parCode.set(l.code, (parCode.get(l.code) || 0) + l.valeur));
  const parts = [...parCode].sort((a, b) => b[1] - a[1]).map(([code, valeur], i) => ({ libelle: code, valeur, couleur: PALETTE[i % PALETTE.length] }));
  parts.push({ libelle: 'Liquidités', valeur: c.liquidites, couleur: 'var(--surface-3)' });
  const total = c.valeurTotale || 1;
  $('#repartition').innerHTML = donut(parts) + `<div class="legende">${parts.map((p) => `<div><i style="background:${p.couleur}"></i><span>${esc(p.libelle)}</span><span class="nb discret">${((p.valeur / total) * 100).toFixed(1).replace('.', ',')} %</span></div>`).join('')}</div>`;
}

// ------------------------------------------------------------------ marché

function vueMarche(main, code) {
  main.innerHTML = `<div class="titre-vue"><div><h1>Marché</h1><p>Touchez un titre pour voir sa courbe et passer un ordre</p></div>${pastilleDirect()}</div>
    <div class="outils-marche">
      <label class="saisie">${ico('recherche')}<input id="recherche" type="search" placeholder="Rechercher un titre" value="${esc(S.recherche)}" autocomplete="off"></label>
      <div class="segmente" id="filtre">${[['tous', 'Tous'], ['action', 'Actions'], ['obligation', 'Obligations']].map(([k, l]) => `<button data-filtre="${k}" aria-pressed="${S.filtre === k}">${l}</button>`).join('')}</div>
    </div>
    <div class="grille-marche">
      <section class="carte"><div class="liste" id="titres"><div class="vide">Chargement des cotations…</div></div></section>
      <aside class="carte panneau" id="panneau" aria-label="Détail et ordre"></aside>
    </div>
    <div class="voile" id="voile"></div>`;
  $('#recherche').oninput = (e) => { S.recherche = e.target.value; listeTitres(true); };
  $$('#filtre button').forEach((b) => (b.onclick = () => {
    S.filtre = b.dataset.filtre;
    $$('#filtre button').forEach((x) => x.setAttribute('aria-pressed', x === b));
    listeTitres(true);
  }));
  $('#voile').onclick = fermerFeuille;
  if (code) selectionner(code.toUpperCase(), true);
  else if (!mobile() && (S.selection || S.titres[0])) selectionner(S.selection || S.titres[0].code, false);
  listeTitres(true);
}

function listeTitres(sansFlash = false) {
  const el = $('#titres');
  if (!el || !S.titres.length) return;
  const q = S.recherche.trim().toLowerCase();
  const titres = S.titres.filter((t) => (S.filtre === 'tous' || (S.filtre === 'obligation') === estObligation(t))
    && (!q || t.code.toLowerCase().includes(q) || t.libelle.toLowerCase().includes(q)));
  el.innerHTML = titres.length ? titres.map((t) => `
      <div class="ligne" data-code="${esc(t.code)}" role="button" tabindex="0" aria-selected="${t.code === S.selection}">
        <div class="nom"><span class="pastille-code ${estObligation(t) ? 'obligation' : ''}">${esc(t.code)}</span>
          <div style="min-width:0"><div class="code">${esc(t.libelle)}</div><div class="lib"><span class="etiquette ${estObligation(t) ? 'obligation' : ''}">${esc(t.type)}</span></div></div></div>
        ${spark(S.histo[t.code])}
        <div class="droite"><span class="prix nb ${sansFlash ? '' : flashClasse(t.code)}">${eur(t.cours)}</span>${badge(t.variation)}</div>
      </div>`).join('') : '<div class="vide">Aucun titre ne correspond.</div>';
  $$('.ligne', el).forEach((l) => {
    l.onclick = () => selectionner(l.dataset.code, true);
    l.onkeydown = (e) => e.key === 'Enter' && l.click();
  });
}

function selectionner(code, ouvrir) {
  if (!S.parCode.has(code) && S.titres.length) return;
  S.selection = code;
  $$('#titres .ligne').forEach((l) => l.setAttribute('aria-selected', l.dataset.code === code));
  construirePanneau();
  if (ouvrir && mobile()) {
    $('#panneau').classList.add('ouvert');
    $('#voile').classList.add('ouvert');
  }
}

function fermerFeuille() {
  $('#panneau')?.classList.remove('ouvert');
  $('#voile')?.classList.remove('ouvert');
}
addEventListener('keydown', (e) => e.key === 'Escape' && fermerFeuille());

function conditionsBanque() {
  const b = S.info?.banques.find((x) => x.nom === S.banque);
  return b || { taux: 0.003, minimum: 1 };
}

function construirePanneau() {
  const p = $('#panneau');
  const code = S.selection;
  if (!p || !code) return;
  const t = S.parCode.get(code) || { code, libelle: '', type: '', cours: 0, variation: 0, details: '' };
  const pfs = S.compte?.portefeuilles.map((x) => x.nom) || ['Principal'];
  p.innerHTML = `
    <div class="entete-titre">
      <div><h2>${esc(t.code)}</h2><p id="p-lib">${esc(t.libelle)}</p></div>
      <div style="display:flex;gap:8px;align-items:flex-start">
        <div><div class="cours-grand nb" id="p-cours">${eur(t.cours)}</div><div style="text-align:right" id="p-var">${badge(t.variation)}</div></div>
        <button class="btn icone fantome fermer-feuille" aria-label="Fermer">${ico('fermer')}</button>
      </div>
    </div>
    <div class="graphique" id="p-graph"></div>
    <div class="details-titre" id="p-details">${esc(t.type)} · ${esc(t.details)}</div>
    <form class="form-ordre" id="form-ordre" novalidate>
      <div class="segmente ordre">${['ACHAT', 'VENTE'].map((s) => `<button type="button" data-sens="${s}" aria-pressed="${S.sensOrdre === s}">${s === 'ACHAT' ? 'Acheter' : 'Vendre'}</button>`).join('')}</div>
      <div class="segmente type-ordre" role="radiogroup" aria-label="Type d'ordre">${[['MARCHE', 'Au marché'], ['LIMITE', 'Limite'], ['STOP', 'Stop']].map(([k, l]) => `<button type="button" data-type="${k}" aria-pressed="${S.typeOrdre === k}">${l}</button>`).join('')}</div>
      <label class="champ"><span>Portefeuille</span><div class="saisie"><select name="portefeuille">${pfs.map((n) => `<option>${esc(n)}</option>`).join('')}</select></div></label>
      <label class="champ"><span>Quantité</span><div class="saisie"><input name="quantite" type="number" inputmode="numeric" min="1" step="1" value="10"></div></label>
      <div class="quantites">${[1, 10, 50, 100].map((q) => `<button type="button" class="puce" data-q="${q}">${q}</button>`).join('')}<button type="button" class="puce" data-q="max">Max</button></div>
      <label class="champ ${S.typeOrdre === 'MARCHE' ? 'cache' : ''}" id="champ-prix"><span id="libelle-prix">${S.typeOrdre === 'STOP' ? 'Seuil de déclenchement (€)' : 'Prix limite (€)'}</span><div class="saisie"><input name="prix" inputmode="decimal" autocomplete="off" placeholder="${eur(t.cours)}"></div></label>
      <div class="recap" id="recap"></div>
      <button class="btn plein" id="envoyer"></button>
      <p class="note" id="note-type"></p>
      <p class="note">Estimation hors impact de marché · courtage ${(conditionsBanque().taux * 100).toFixed(2).replace('.', ',')} % (min ${eur(conditionsBanque().minimum)})</p>
    </form>`;
  $('.fermer-feuille', p).onclick = fermerFeuille;
  const form = $('#form-ordre');
  $$('[data-sens]', form).forEach((b) => (b.onclick = () => {
    S.sensOrdre = b.dataset.sens;
    $$('[data-sens]', form).forEach((x) => x.setAttribute('aria-pressed', x === b));
    majPanneau();
  }));
  $$('[data-type]', form).forEach((b) => (b.onclick = () => {
    S.typeOrdre = b.dataset.type;
    $$('[data-type]', form).forEach((x) => x.setAttribute('aria-pressed', x === b));
    $('#champ-prix').classList.toggle('cache', S.typeOrdre === 'MARCHE');
    $('#libelle-prix').textContent = S.typeOrdre === 'STOP' ? 'Seuil de déclenchement (€)' : 'Prix limite (€)';
    if (S.typeOrdre !== 'MARCHE') {
      if (!form.prix.value) form.prix.value = (S.parCode.get(S.selection)?.cours || 0).toFixed(2).replace('.', ',');
      form.prix.focus();
      form.prix.select();
    }
    majPanneau();
  }));
  form.prix.oninput = majPanneau;
  $$('[data-q]', form).forEach((b) => (b.onclick = () => {
    form.quantite.value = b.dataset.q === 'max' ? Math.max(1, quantiteMax()) : b.dataset.q;
    majPanneau();
  }));
  form.quantite.oninput = majPanneau;
  form.portefeuille.onchange = majPanneau;
  form.addEventListener('submit', envoyerOrdre);
  requestAnimationFrame(() => majPanneau(true));
}

function detenu(code, pf) {
  const p = S.compte?.portefeuilles.find((x) => x.nom === pf);
  return p?.positions.find((l) => l.code === code)?.quantite || 0;
}

function quantiteMax() {
  const form = $('#form-ordre');
  const t = S.parCode.get(S.selection);
  if (!form || !t) return 0;
  if (S.sensOrdre === 'VENTE') return detenu(t.code, form.portefeuille.value);
  const { taux, minimum } = conditionsBanque();
  const unitaire = S.typeOrdre !== 'MARCHE' && prixSaisi() > 0 ? prixSaisi() : t.cours;
  return Math.max(0, Math.floor((((S.compte?.liquidites || 0) - minimum) / (unitaire * (1 + taux))) * 0.995));
}

function prixSaisi() {
  const v = parseFloat(($('#form-ordre')?.prix.value || '').replace(/[\s€]/g, '').replace(',', '.'));
  return Number.isFinite(v) ? v : NaN;
}

function majPanneau(premier = false) {
  const form = $('#form-ordre');
  const t = S.parCode.get(S.selection);
  if (!form || !t) return;
  const cours = $('#p-cours');
  if (!premier) {
    const f = flashClasse(t.code);
    if (f && cours.textContent !== eur(t.cours)) {
      cours.classList.remove('flash-hausse', 'flash-baisse');
      void cours.offsetWidth;
      cours.classList.add(f);
    }
  }
  cours.textContent = eur(t.cours);
  $('#p-var').innerHTML = badge(t.variation);
  $('#p-details').textContent = `${t.type} · ${t.details}`;
  $('#p-lib').textContent = t.libelle;
  dessinerGraphique($('#p-graph'), S.histo[t.code]);
  // Liste des portefeuilles à jour (création depuis un autre appareil).
  const noms = S.compte?.portefeuilles.map((x) => x.nom) || [];
  const select = form.portefeuille;
  if (noms.length && noms.join('|') !== [...select.options].map((o) => o.value).join('|')) {
    const v = select.value;
    select.innerHTML = noms.map((n) => `<option>${esc(n)}</option>`).join('');
    if (noms.includes(v)) select.value = v;
  }
  const q = Math.max(0, parseInt(form.quantite.value, 10) || 0);
  const { taux, minimum } = conditionsBanque();
  const conditionnel = S.typeOrdre !== 'MARCHE';
  const unitaire = conditionnel && prixSaisi() > 0 ? prixSaisi() : t.cours;
  const brut = q * unitaire;
  const frais = q ? Math.max(minimum, brut * taux) : 0;
  const achat = S.sensOrdre === 'ACHAT';
  const total = achat ? brut + frais : Math.max(0, brut - frais);
  const possede = detenu(t.code, select.value);
  $('#recap').innerHTML = `
    <div><span>Cours actuel</span><span class="nb">${eur(t.cours)}</span></div>
    <div><span>${conditionnel ? 'Montant au prix indiqué' : 'Montant estimé'}</span><span class="nb">${eur(brut)}</span></div>
    <div><span>Frais de courtage</span><span class="nb">${eur(frais)}</span></div>
    <div class="total"><span>${achat ? 'Total débité' : 'Total crédité'}</span><span class="nb">≈ ${eur(total)}</span></div>
    <div><span>${achat ? 'Liquidités disponibles' : 'Titres détenus'}</span><span class="nb">${achat ? eur(S.compte?.liquidites || 0) : entier.format(possede)}</span></div>`;
  const envoyer = $('#envoyer');
  envoyer.className = `btn plein ${achat ? 'achat' : 'vente'}`;
  const quoi = `${q ? entier.format(q) + ' ' : ''}${t.code}`;
  envoyer.textContent = S.typeOrdre === 'LIMITE' ? `Placer : ${achat ? 'achat' : 'vente'} limite ${quoi}`
    : S.typeOrdre === 'STOP' ? `Placer : ${achat ? 'achat stop' : 'stop-loss'} ${quoi}`
    : `${achat ? 'Acheter' : 'Vendre'} ${quoi}`;
  $('#note-type').textContent = S.typeOrdre === 'LIMITE'
    ? (achat ? 'Exécuté dès que le prix tombe à la limite ou moins.' : 'Exécuté dès que le prix atteint la limite ou plus.')
    : S.typeOrdre === 'STOP'
      ? (achat ? 'Achat déclenché si le cours monte jusqu\'au seuil.' : 'Vente déclenchée si le cours baisse jusqu\'au seuil.')
      : '';
  $('#note-type').classList.toggle('cache', !conditionnel);
}

async function envoyerOrdre(e) {
  e.preventDefault();
  const form = e.currentTarget;
  const bouton = $('#envoyer');
  const q = parseInt(form.quantite.value, 10);
  if (!q || q < 1) return toast('Quantité invalide', 'Indiquez un nombre entier de titres.', 'erreur');
  const donnees = { code: S.selection, sens: S.sensOrdre, quantite: q, portefeuille: form.portefeuille.value, type: S.typeOrdre };
  if (S.typeOrdre !== 'MARCHE') {
    const p = prixSaisi();
    if (!(p > 0)) return toast('Prix manquant', S.typeOrdre === 'STOP' ? 'Indiquez le seuil de déclenchement.' : 'Indiquez le prix limite.', 'erreur');
    donnees.prix = p;
  }
  bouton.disabled = true;
  try {
    const r = await api('ordre', donnees);
    if (r.enAttente) {
      toast(`Ordre #${r.ordre.id} en attente`, `${r.ordre.description}. Suivi dans l'onglet Ordres.`, 'info');
      S.compte = await api('compte');
      majCompte();
      if (mobile()) setTimeout(fermerFeuille, 350);
      return;
    }
    toast(`${r.sens === 'ACHAT' ? 'Achat' : 'Vente'} exécuté : ${entier.format(r.quantite)} ${r.code}`,
      `à ${eur(r.prix)} · frais ${eur(r.frais)} · net ${eur(r.montantNet)}`, 'succes');
    S.compte = await api('compte');
    majCompte();
    if (mobile()) setTimeout(fermerFeuille, 350);
  } catch (ex) {
    toast('Ordre refusé', ex.message, 'erreur');
  } finally {
    bouton.disabled = false;
  }
}

// ------------------------------------------------------------------ ordres et historique

async function vueOrdres(main) {
  main.innerHTML = `<div class="titre-vue"><div><h1>Ordres</h1><p>Ordres en attente et mouvements du compte</p></div>${pastilleDirect()}</div>
    <section class="carte"><header><h2>Ordres en attente</h2><span class="discret" id="nb-attente"></span></header><div id="attente"><div class="vide">Chargement…</div></div></section>
    <section class="carte" style="margin-top:16px"><header><h2>Toutes les opérations</h2></header><div id="operations"><div class="vide">Chargement…</div></div></section>`;
  remplirAttente();
  try {
    remplirOperations(await api('historique'));
  } catch (e) {
    toast('Historique indisponible', e.message, 'erreur');
  }
}

function remplirAttente() {
  const el = $('#attente');
  if (!el || !S.compte) return;
  const ordres = S.compte.ordres || [];
  $('#nb-attente').textContent = ordres.length ? `${ordres.length} ordre${ordres.length > 1 ? 's' : ''}` : '';
  el.innerHTML = ordres.length ? ordres.map((o) => {
    const t = S.parCode.get(o.code);
    return `<div class="operation ordre-attente">
        <div class="lib"><span class="etiquette">${o.type === 'STOP' ? 'Stop' : 'Limite'}</span> ${esc(o.description)}</div>
        <button class="btn" data-annuler="${o.id}">Annuler</button>
        <div class="date">#${o.id} · ${esc(o.portefeuille)}${t ? ` · cours actuel ${eur(t.cours)}` : ''}</div></div>`;
  }).join('') : '<div class="vide">Aucun ordre en attente. Choisissez « Limite » ou « Stop » en passant un ordre.</div>';
  $$('[data-annuler]', el).forEach((b) => (b.onclick = async () => {
    const id = Number(b.dataset.annuler);
    b.disabled = true;
    S.annulesIci.add(id);
    try {
      S.compte = await api('annuler', { id });
      toast(`Ordre #${id} annulé`, 'Aucun frais n\'est prélevé pour un ordre annulé.', 'info');
      majCompte();
      remplirOperations(await api('historique'));
    } catch (ex) {
      S.annulesIci.delete(id);
      b.disabled = false;
      toast('Annulation impossible', ex.message, 'erreur');
    }
  }));
}

function remplirOperations(ops) {
  const el = $('#operations');
  if (!el) return;
  const date = new Intl.DateTimeFormat('fr-FR', { dateStyle: 'medium', timeStyle: 'short' });
  el.innerHTML = ops.length ? ops.map((o) => `
      <div class="operation"><div class="lib">${esc(o.libelle)}</div>
        <div class="montant nb ${sens(o.montant)}">${eurSigne(o.montant)}</div>
        <div class="date">${date.format(new Date(o.date))}</div></div>`).join('') : '<div class="vide">Aucune opération.</div>';
}

// ------------------------------------------------------------------ salle de marché publique

function afficherDirect(code) {
  S.vue = 'direct';
  if (code) S.selection = decodeURIComponent(code).toUpperCase();
  app.innerHTML = `<div class="page-direct">
      <div class="bandeau"><div class="piste" id="piste"></div></div>
      <header class="entete-direct">
        <a class="marque" href="#/">${EMBLEME}<span>Cotalis<small>Salle de marché</small></span></a>
        <div style="display:flex;gap:6px;align-items:center">${pastilleDirect()}
          <button class="btn icone fantome" data-action="theme" aria-label="Changer de thème">${iconeTheme()}</button>
          <a class="btn principal" href="${S.jeton ? '#/portefeuille' : '#/'}">${S.jeton ? 'Mon espace' : 'Se connecter'}</a></div>
      </header>
      <main>
        <div class="titre-vue"><div><h1>Salle de marché</h1><p id="resume">Connexion au marché…</p></div></div>
        <div class="tuiles" id="tuiles"></div>
        <section class="carte panneau-direct">
          <div class="entete-titre" style="display:flex;justify-content:space-between;padding:18px 18px 0">
            <div><h2 style="margin:0;font-size:18px" id="d-code"></h2><p style="margin:2px 0 0;color:var(--discret);font-size:13px" id="d-lib"></p></div>
            <div style="text-align:right"><div class="nb" style="font-size:26px;font-weight:700" id="d-cours"></div><div id="d-var"></div></div>
          </div>
          <div class="graphique" id="d-graph"></div>
          <div style="height:14px"></div>
        </section>
      </main></div>`;
  $$('[data-action=theme]').forEach((b) => (b.onclick = basculerTheme));
  assurerFlux();
  chargerMarche().catch((e) => toast('Marché indisponible', e.message, 'erreur'));
  majDirect();
}

function majDirect() {
  if (!$('#tuiles') || !S.titres.length) return;
  if (!S.selection || !S.parCode.has(S.selection)) S.selection = S.titres[0].code;
  const hausses = S.titres.filter((t) => t.variation > 0).length;
  $('#resume').textContent = `${S.titres.length} titres cotés · ${hausses} en hausse · ${S.titres.length - hausses} en baisse ou stables`;
  const elements = S.titres.map((t) => `<span><b>${esc(t.code)}</b><span class="nb">${eur(t.cours)}</span> <span class="${sens(t.variation)}">${fleche(t.variation)}${pct(t.variation)}</span></span>`).join('');
  $('#piste').innerHTML = elements + elements;
  $('#tuiles').innerHTML = S.titres.map((t) => `
      <div class="carte tuile ${sens(t.variation)}" data-code="${esc(t.code)}" aria-selected="${t.code === S.selection}" role="button" tabindex="0">
        <div class="haut"><b>${esc(t.code)}</b>${badge(t.variation)}</div>
        <div class="lib">${esc(t.libelle)}</div>
        <div class="prix nb ${flashClasse(t.code)}">${eur(t.cours)}</div>
        ${spark(S.histo[t.code], 160, 34)}
      </div>`).join('');
  $$('#tuiles .tuile').forEach((el) => {
    el.onclick = () => { S.selection = el.dataset.code; majDirect(); };
    el.onkeydown = (e) => e.key === 'Enter' && el.click();
  });
  const t = S.parCode.get(S.selection);
  $('#d-code').textContent = t.code;
  $('#d-lib').textContent = `${t.libelle} · ${t.type}`;
  $('#d-cours').textContent = eur(t.cours);
  $('#d-var').innerHTML = badge(t.variation);
  dessinerGraphique($('#d-graph'), S.histo[t.code]);
}

// ------------------------------------------------------------------ démarrage

addEventListener('resize', () => {
  if (S.vue === 'marche') majPanneau(true);
  else if (S.vue === 'direct') majDirect();
});
document.addEventListener('visibilitychange', () => {
  // Retour sur l'onglet (téléphone sorti de veille) : on rattrape les cours manqués.
  if (!document.hidden && S.titres.length && S.vue !== 'connexion') chargerMarche().catch(() => {});
});
route();
