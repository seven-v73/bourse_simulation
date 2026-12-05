// Thème appliqué avant le premier rendu : pas de flash clair/sombre.
// (Fichier séparé et non script en ligne : la politique de sécurité du contenu interdit les scripts en ligne.)
document.documentElement.dataset.theme = localStorage.getItem('cotalis.theme')
  || (matchMedia('(prefers-color-scheme: light)').matches ? 'light' : 'dark');
