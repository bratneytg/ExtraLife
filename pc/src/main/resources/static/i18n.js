// Internacionalización estilo gettext: la clave es el texto en español (idioma por defecto).
// Para añadir un idioma, añade un diccionario con las traducciones; lo que falte se muestra en español.
window.I18N = {
  lang: 'es',
  dict: {
    en: {
      'Inicio': 'Home', 'Vincular móvil': 'Pair phone', 'Dispositivos': 'Devices', 'Archivo': 'Archive', 'Personas': 'People',
      'Integridad y copia': 'Integrity & backup', 'Acceso remoto': 'Remote access', 'Actividad': 'Activity',
      'Ajustes': 'Settings', 'Estado': 'Status', 'Espacio en disco': 'Disk space', 'libres de': 'free of',
      'Archivado': 'Archived', 'archivos': 'files', 'Conexión': 'Connection', 'Recibiendo': 'Receiving',
      'En pausa': 'Paused', 'Directorio raíz': 'Root folder', 'Abrir en el Explorador': 'Open in Explorer',
      'Dispositivos vinculados': 'Paired devices', 'Ninguno todavía': 'None yet', 'En línea': 'Online',
      'Desconectado': 'Offline', 'Revocar acceso': 'Revoke access', 'Renombrar': 'Rename',
      'Actividad reciente': 'Recent activity', 'Generar código QR': 'Generate QR code',
      'Escanea este código con la app ExtraLife del móvil': 'Scan this code with the ExtraLife phone app',
      'Caduca en': 'Expires in', 'Cancelar': 'Cancel', 'Guardar': 'Save', 'Básicos': 'Basic', 'Avanzados': 'Advanced',
      'Arrancar con Windows': 'Start with Windows', 'Idioma': 'Language', 'Nombre del PC': 'PC name',
      'Verificar ahora': 'Verify now', 'Copiar ahora': 'Back up now', 'Exportar registros': 'Export logs',
      'Reconstruir índice': 'Rebuild index', 'Activar Funnel': 'Enable Funnel', 'Desactivar Funnel': 'Disable Funnel',
      'Guardado': 'Saved', 'Carpetas': 'Folders', 'Todos': 'All', 'Cargar más': 'Load more',
      'Cable USB': 'USB cable', 'Conectado': 'Connected', 'Almacenamiento': 'Storage',
      'General': 'General', 'Transferencias': 'Transfers', 'Integridad': 'Integrity', 'Sistema': 'System',
      'Espacio de las copias de seguridad': 'Backup storage used', 'Calculando…': 'Calculating…', 'Calculado': 'Calculated',
      'Recalcular': 'Recalculate', 'ocupan en total las copias de ExtraLife': 'used in total by ExtraLife backups',
      'del disco del archivo': 'of the archive disk', 'Fotos': 'Photos', 'Vídeos': 'Videos',
      'Manifiestos y miniaturas': 'Manifests & thumbnails', 'Copia secundaria': 'Secondary backup',
      'Otros archivos del disco': 'Other files on disk', 'Archivo principal': 'Main archive',
      'Miniaturas del PC (caché)': 'PC thumbnails (cache)', 'Se pueden regenerar; no son copias': 'Can be regenerated; not backups',
      'Sin configurar': 'Not set up', 'no disponible (¿disco desconectado?)': 'unavailable (disk disconnected?)',
      'Ocupa ahora': 'Currently uses', 'Destino': 'Target',
      'Está en el mismo disco que el archivo: no protege si falla el disco': 'Same disk as the archive: no protection if the disk fails'
    }
  }
};
window.t = function (s) {
  const d = window.I18N.dict[window.I18N.lang];
  return (d && d[s]) || s;
};
