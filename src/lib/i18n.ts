export type Lang = 'en' | 'ar';

export interface Translations {
  brand: string;
  nav: {
    overview: string;
    live: string;
    history: string;
    settings: string;
    project: string;
  };
  downloadZip: string;
  downloading: string;
  overview: {
    kicker: string;
    headline: string;
    subtitle: string;
    startLive: string;
    voiceInput: string;
    openSettings: string;
    connectionStatus: string;
    screenSharing: string;
    screenOn: string;
    screenOff: string;
    currentProvider: string;
    activeModel: string;
    recentTasks: string;
    noTasks: string;
    clearHistory: string;
    envNoticeTitle: string;
    envNoticeBody: string;
    inspectFiles: string;
  };
  live: {
    title: string;
    currentTask: string;
    defaultTask: string;
    shareScreen: string;
    stopShare: string;
    enableMic: string;
    stopMic: string;
    voiceActivity: string;
    previewOff: string;
    previewNote: string;
    pause: string;
    resume: string;
    interrupt: string;
    stop: string;
    start: string;
    transcript: string;
    sendPlaceholder: string;
    send: string;
    timeline: string;
    simulateSensitive: string;
    confirmTitle: string;
    confirmBody: string;
    confirmApprove: string;
    confirmCancel: string;
  };
  settings: {
    title: string;
    subtitle: string;
    providersHeading: string;
    selected: string;
    useProvider: string;
    capabilitiesHeading: string;
    apiKeyHeading: string;
    apiKeyDisclosure: string;
    apiKeyLabel: string;
    endpointLabel: string;
    modelLabel: string;
    save: string;
    deleteKey: string;
    testConnection: string;
    savedKeyLabel: string;
    noKeySaved: string;
    languageHeading: string;
    permissionsHeading: string;
    privacyHeading: string;
  };
  history: {
    title: string;
    subtitle: string;
    tasksTab: string;
    auditTab: string;
    emptyTasks: string;
    emptyAudit: string;
    clearAll: string;
  };
  project: {
    title: string;
    subtitle: string;
    filesTab: string;
    diagnosticsTab: string;
    searchPlaceholder: string;
    copyFile: string;
    copied: string;
    logsHeading: string;
    clearLogs: string;
    metricsHeading: string;
    parityTestsHeading: string;
    runParityTests: string;
    androidTestsHeading: string;
  };
}

export const STRINGS: Record<Lang, Translations> = {
  en: {
    brand: 'Androidive',
    nav: {
      overview: 'Overview',
      live: 'Live Session',
      history: 'History',
      settings: 'Settings',
      project: 'Android Project',
    },
    downloadZip: 'Download ZIP',
    downloading: 'Preparing...',
    overview: {
      kicker: 'Phase 1 foundation · Kotlin & Jetpack Compose',
      headline: 'Real-time agent core for Android',
      subtitle:
        'An open-source foundation for natural voice interaction, authorized screen sharing, provider-agnostic AI routing, and user-confirmed actions. Test the session state machine interactively here or download the complete Android Studio project.',
      startLive: 'Start Live Session',
      voiceInput: 'Voice Input',
      openSettings: 'Open Settings',
      connectionStatus: 'Session state',
      screenSharing: 'Screen sharing',
      screenOn: 'Active (sampled frames)',
      screenOff: 'Inactive',
      currentProvider: 'Current provider',
      activeModel: 'Model',
      recentTasks: 'Recent tasks',
      noTasks: 'No sessions recorded yet. Start a live session to save local history.',
      clearHistory: 'Clear history',
      envNoticeTitle: 'Android build environment note',
      envNoticeBody:
        'This browser sandbox runs Node.js without JDK, Gradle, or Android SDK. All 77 Kotlin, Gradle wrapper, XML, database migration, diagnostics, multi-provider adapter, cloud-build guide, test, and audit documentation files are generated and ready for Android Studio or GitHub Actions.',
      inspectFiles: 'Browse project files',
    },
    live: {
      title: 'Live session',
      currentTask: 'Current task',
      defaultTask: 'Observe screen layout and suggest the next step without autonomous execution.',
      shareScreen: 'Share screen',
      stopShare: 'Stop sharing',
      enableMic: 'Enable mic',
      stopMic: 'Mute mic',
      voiceActivity: 'Voice activity',
      previewOff: 'Screen preview inactive. Share a display or window in this browser to inspect sampled frame capture.',
      previewNote: 'Phase 1 enforces sampled image capture (0.5–1.0 FPS) for compatible providers rather than claiming continuous full-frame-rate video.',
      pause: 'Pause',
      resume: 'Resume',
      interrupt: 'Interrupt',
      stop: 'Stop',
      start: 'Connect',
      transcript: 'Conversation transcript',
      sendPlaceholder: 'Send a prompt to step the agent loop...',
      send: 'Send',
      timeline: 'Agent activity timeline',
      simulateSensitive: 'Test confirmation gate',
      confirmTitle: 'Confirm sensitive action',
      confirmBody: 'Androidive requires explicit approval before sensitive or irreversible operations.',
      confirmApprove: 'Approve mock action',
      confirmCancel: 'Cancel',
    },
    settings: {
      title: 'Settings',
      subtitle: 'Configure AI providers, local credentials, model capabilities, language direction, and security posture.',
      providersHeading: 'AI providers',
      selected: 'Selected',
      useProvider: 'Select',
      capabilitiesHeading: 'Capability matrix',
      apiKeyHeading: 'API key management',
      apiKeyDisclosure:
        'On Android, keys are encrypted locally using Android Keystore (AES-256-GCM). Direct client-side keys can still be extracted from a rooted or compromised device. Use the SessionTokenProvider interface with a backend issuing short-lived credentials for production builds.',
      apiKeyLabel: 'API key',
      endpointLabel: 'Optional custom endpoint (https:// or wss://)',
      modelLabel: 'Supported model',
      save: 'Save key',
      deleteKey: 'Delete key',
      testConnection: 'Test connection',
      savedKeyLabel: 'Stored key',
      noKeySaved: 'None stored',
      languageHeading: 'Language & direction',
      permissionsHeading: 'Android permissions overview',
      privacyHeading: 'Privacy defaults',
    },
    history: {
      title: 'History & audit log',
      subtitle: 'Local browser persistence mirroring Room TaskRecordEntity and AuditEventEntity tables.',
      tasksTab: 'Tasks',
      auditTab: 'Audit events',
      emptyTasks: 'No completed sessions yet.',
      emptyAudit: 'No action audit events recorded yet.',
      clearAll: 'Clear all records',
    },
    project: {
      title: 'Android Studio project & diagnostics',
      subtitle: 'Inspect all generated Kotlin/Compose modules, copy files, review secret-redacted logs, and verify honest test status.',
      filesTab: 'Project files',
      diagnosticsTab: 'Diagnostics & tests',
      searchPlaceholder: 'Filter files by path or module...',
      copyFile: 'Copy file',
      copied: 'Copied',
      logsHeading: 'Structured log stream (secret-redacted)',
      clearLogs: 'Clear logs',
      metricsHeading: 'Session lifecycle metrics',
      parityTestsHeading: 'Browser-runnable logic parity checks',
      runParityTests: 'Run logic checks',
      androidTestsHeading: 'Android / Gradle test status',
    },
  },
  ar: {
    brand: 'أندرويديف',
    nav: {
      overview: 'نظرة عامة',
      live: 'الجلسة المباشرة',
      history: 'السجل',
      settings: 'الإعدادات',
      project: 'مشروع أندرويد',
    },
    downloadZip: 'تنزيل ZIP',
    downloading: 'جارٍ التجهيز...',
    overview: {
      kicker: 'المرحلة الأولى · Kotlin و Jetpack Compose',
      headline: 'نواة الوكيل الفوري لنظام أندرويد',
      subtitle:
        'أساس مفتوح المصدر للتفاعل الصوتي الطبيعي ومشاركة الشاشة المصرح بها وتوجيه مزودي الذكاء الاصطناعي وتنفيذ الإجراءات بموافقة المستخدم. جرّب آلة الحالة هنا أو نزّل مشروع Android Studio الكامل.',
      startLive: 'بدء جلسة مباشرة',
      voiceInput: 'إدخال صوتي',
      openSettings: 'فتح الإعدادات',
      connectionStatus: 'حالة الجلسة',
      screenSharing: 'مشاركة الشاشة',
      screenOn: 'نشطة (لقطات مجدولة)',
      screenOff: 'متوقفة',
      currentProvider: 'المزود الحالي',
      activeModel: 'النموذج',
      recentTasks: 'المهام الأخيرة',
      noTasks: 'لا توجد جلسات مسجلة بعد. ابدأ جلسة مباشرة لحفظ السجل محلياً.',
      clearHistory: 'مسح السجل',
      envNoticeTitle: 'ملاحظة بيئة بناء أندرويد',
      envNoticeBody:
        'تعمل هذه البيئة على Node.js بدون JDK أو Gradle أو Android SDK. تم توليد جميع ملفات Kotlin و Gradle wrapper و XML والهجرة الآمنة لقاعدة البيانات والتشخيص ومحولات المزودين ودليل البناء السحابي والاختبارات (77 ملفاً) وهي جاهزة لـ Android Studio أو GitHub Actions.',
      inspectFiles: 'تصفح ملفات المشروع',
    },
    live: {
      title: 'الجلسة المباشرة',
      currentTask: 'المهمة الحالية',
      defaultTask: 'ملاحظة تخطيط الشاشة واقتراح الخطوة التالية دون تنفيذ تلقائي.',
      shareScreen: 'مشاركة الشاشة',
      stopShare: 'إيقاف المشاركة',
      enableMic: 'تفعيل الميكروفون',
      stopMic: 'كتم الميكروفون',
      voiceActivity: 'نشاط الصوت',
      previewOff: 'معاينة الشاشة غير نشطة. شارك شاشة أو نافذة في هذا المتصفح لمعاينة الالتقاط المجدول.',
      previewNote: 'تلتزم المرحلة الأولى بالتقاط صور مجدولة (0.5–1.0 إطار/ثانية) للمزودين الداعمين بدلاً من ادعاء فيديو مستمر كامل.',
      pause: 'إيقاف مؤقت',
      resume: 'استئناف',
      interrupt: 'مقاطعة',
      stop: 'إيقاف',
      start: 'اتصال',
      transcript: 'نص المحادثة',
      sendPlaceholder: 'أرسل طلباً لتجربة دورة الوكيل...',
      send: 'إرسال',
      timeline: 'الجدول الزمني للوكيل',
      simulateSensitive: 'اختبار بوابة التأكيد',
      confirmTitle: 'تأكيد إجراء حساس',
      confirmBody: 'يتطلب أندرويديف موافقة صريحة قبل تنفيذ العمليات الحساسة أو غير القابلة للتراجع.',
      confirmApprove: 'الموافقة على الإجراء التجريبي',
      confirmCancel: 'إلغاء',
    },
    settings: {
      title: 'الإعدادات',
      subtitle: 'تهيئة مزودي الذكاء الاصطناعي، المفاتيح المحلية، قدرات النماذج، اتجاه اللغة، وإعدادات الأمان.',
      providersHeading: 'مزودو الذكاء الاصطناعي',
      selected: 'مختار',
      useProvider: 'اختيار',
      capabilitiesHeading: 'مصفوفة القدرات',
      apiKeyHeading: 'إدارة مفاتيح API',
      apiKeyDisclosure:
        'في أندرويد يتم تشفير المفاتيح محلياً عبر Android Keystore (AES-256-GCM). قد تظل المفاتيح المخزنة على الجهاز قابلة للاستخراج من جهاز مخترق. استخدم SessionTokenProvider مع خادم يصدر رموزاً قصيرة العمر للإصدارات الإنتاجية.',
      apiKeyLabel: 'مفتاح API',
      endpointLabel: 'نقطة نهاية مخصصة اختيارية (https:// أو wss://)',
      modelLabel: 'النموذج المدعوم',
      save: 'حفظ المفتاح',
      deleteKey: 'حذف المفتاح',
      testConnection: 'اختبار الاتصال',
      savedKeyLabel: 'المفتاح المحفوظ',
      noKeySaved: 'لا يوجد مفتاح',
      languageHeading: 'اللغة والاتجاه',
      permissionsHeading: 'ملخص أذونات أندرويد',
      privacyHeading: 'إعدادات الخصوصية الافتراضية',
    },
    history: {
      title: 'السجل وتدقيق الأحداث',
      subtitle: 'تخزين محلي في المتصفح يحاكي جداول Room TaskRecordEntity و AuditEventEntity.',
      tasksTab: 'المهام',
      auditTab: 'أحداث التدقيق',
      emptyTasks: 'لا توجد جلسات مكتملة بعد.',
      emptyAudit: 'لا توجد أحداث تدقيق مسجلة بعد.',
      clearAll: 'مسح جميع السجلات',
    },
    project: {
      title: 'مشروع Android Studio والتشخيص',
      subtitle: 'تصفح جميع ملفات Kotlin/Compose المولّدة وانسخها، وراجع السجلات المنقّاة من الأسرار وحالة الاختبارات.',
      filesTab: 'ملفات المشروع',
      diagnosticsTab: 'التشخيص والاختبارات',
      searchPlaceholder: 'ابحث عن ملف بالمسار أو الوحدة...',
      copyFile: 'نسخ الملف',
      copied: 'تم النسخ',
      logsHeading: 'سجل الأحداث المنقّى من الأسرار',
      clearLogs: 'مسح السجلات',
      metricsHeading: 'مؤشرات دورة حياة الجلسة',
      parityTestsHeading: 'فحوصات المنطق القابلة للتشغيل في المتصفح',
      runParityTests: 'تشغيل الفحوصات',
      androidTestsHeading: 'حالة اختبارات Android / Gradle',
    },
  },
};
