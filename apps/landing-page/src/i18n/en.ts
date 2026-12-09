import type { Dictionary } from "./de";

/**
 * English dictionary. Typed as `Dictionary` so TypeScript flags any key that
 * drifts from the German source shape. ` ` is a non-breaking space.
 */
export const en: Dictionary = {
  header: {
    newsletter: "Newsletter",
    donate: "Donate materials",
    languageGroup: "Language",
  },
  hero: {
    title: "Hestia – Good teaching in the age of AI.",
    subtitle:
      "Be the first to get access to an AI tool that makes lesson planning easy.",
    formTitle: "Subscribe to the newsletter",
  },
  newsletter: {
    placeholder: "you@university.edu",
    submit: "Sign up",
    error: "Something went wrong. Please try again.",
    emailLabel: "Email address",
    success: "Almost done – please confirm the link in your email.",
    heroHint: "Early access to everything we build. Unsubscribe anytime.",
    footerHint: "Just try it out first. Unsubscribe anytime.",
  },
  themeToggle: {
    toLight: "Activate light theme",
    toDark: "Activate dark theme",
  },
  vision: {
    eyebrow: "The vision",
    heading: "AI is changing teaching. The question is what we align it to.",
    p1: {
      pre: "Good teaching in the age of AI doesn't mean shutting AI out. It means integrating it so that, by the end of their studies, students ",
      strong: "can do more than before",
      post: " – because they've learned to work with AI and to master what AI cannot do.",
    },
    p2: {
      pre: "Hestia helps you set up exactly that: aligning your teaching ",
      strong: "with and to AI",
      post: ". Through Constructive Alignment – learning objectives, teaching activities and assessments deliberately aligned with one another – it becomes visible what AI replaces and which skills remain human.",
    },
    p3: "We're not building a shortcut around good teaching, but tools that make it more robust. Openly developed, research-based and tailored to you.",
  },
  pipeline: {
    eyebrow: "Development pipeline",
    heading: "What we'll offer soon",
    intro: {
      pre: "Three tools we're currently building – all following the same principle: consistently aligning interactive teaching to clear learning objectives. You'll get exclusive previews through the ",
      link: "newsletter",
      post: ".",
    },
    tools: [
      {
        title: "Create & check exams",
        description:
          "Design exams and test them for AI vulnerability before they're used. We already support you with this today – using your own exams.",
        status: "in pilot",
        ctaLabel: "Book an appointment",
      },
      {
        title: "Extract learning objectives",
        description:
          "Distil clear, assessable learning objectives from module descriptions and materials – as the foundation for everything else.",
        status: "in development",
        ctaLabel: "Hear about it via newsletter",
      },
      {
        title: "Design active teaching",
        description:
          "Design courses that inspire and activate – with activities that pay into the learning objectives instead of running alongside them.",
        status: "up next",
        ctaLabel: "Hear about it via newsletter",
      },
    ],
  },
  material: {
    eyebrow: "Join the research",
    heading: "Donate materials",
    intro:
      "We can only build Hestia on real teaching – and for that we need your materials. Help us develop a tool that genuinely takes work off your hands. What you share is entirely up to you.",
    offerTitle: "Our offer: The exam check",
    offer: {
      pre: "Want to know how vulnerable your exam is to AI? We test it with you in a joint ",
      strong: "live session",
      post: " – and discuss what that means for grading. Free of charge while we're piloting the format.",
    },
    offerCta: "Request a live session",
    materialsTitle: "Slides, module descriptions, lesson prep",
    materialsBody:
      "Slides, module descriptions, lesson prep. Your contribution to our research and to the capabilities Hestia develops.",
    trustTitle: "What happens to your material",
    trustSubtitle: "Before you upload anything.",
    trustPoints: [
      { title: "Anonymous", description: "No login, no names required in the material." },
      {
        title: "Research only",
        description: "Used exclusively to develop Hestia.",
      },
      {
        title: "Open Science",
        description: "We publish our tool and all data, if you agree to it.",
      },
    ],
    dataConcept: { pre: "How we handle the material is described in the ", link: "privacy policy" },
    uploadCta: "Upload material",
    uploadNote: "You'll be redirected to our Nextcloud.",
  },
  footer: {
    tagline: "Good teaching in the age of AI. An open research initiative.",
    stayUpdated: "Stay up to date",
    copyright: "© 2026 Ben Lenk-Ostendorf",
    imprint: "Imprint",
    privacy: "Privacy",
  },
  banner: {
    testSystem: "Test system",
  },
  imprint: {
    title: "Imprint",
    backToHome: "Back to homepage",
    sections: [
      {
        heading: "Publisher",
        body:
          "Technical University of Munich\n" +
          "Postal address: Arcisstrasse 21, 80333 Munich\n" +
          "Telephone: +49-(0)89-289-01\n" +
          "Fax: +49-(0)89-289-22000\n" +
          "Email: poststelle(at)tum.de",
      },
      {
        heading: "Authorized to represent",
        body:
          "The Technical University of Munich is legally represented by the President Prof. Dr. Thomas F. Hofmann.",
      },
      {
        heading: "VAT identification number",
        body: "DE811193231 (in accordance with § 27a of the German VAT tax act - UStG)",
      },
      {
        heading: "Responsible for content",
        body: "Prof. Dr. Stephan Krusche\nBoltzmannstrasse 3\n85748 Garching",
      },
      {
        heading: "Terms of use",
        body:
          "Texts, images, graphics as well as the design of these Internet pages may be subject to copyright. The following are not protected by copyright according to §5 of copyright law (Urheberrechtsgesetz (UrhG)).\n\n" +
          "Laws, ordinances, official decrees and announcements as well as decisions and officially written guidelines for decisions and other official works that have been published in the official interest for general knowledge, with the restriction that the provisions on prohibition of modification and indication of source in Section 62 (1) to (3) and Section 63 (1) and (2) UrhG apply accordingly.\n\n" +
          "As a private individual, you may use copyrighted material for private and other personal use within the scope of Section 53 UrhG. Any duplication or use of objects such as images, diagrams, sounds or texts in other electronic or printed publications is not permitted without our agreement. This consent will be granted upon request by the person responsible for the content. The reprinting and evaluation of press releases and speeches are generally permitted with reference to the source. Furthermore, texts, images, graphics and other files may be subject in whole or in part to the copyright of third parties. The persons responsible for the content will also provide more detailed information on the existence of possible third-party rights.",
      },
      {
        heading: "Liability disclaimer",
        body:
          "The information provided on this website has been collected and verified to the best of our knowledge and belief. However, there will be no warranty that the information provided is up-to-date, correct, complete, and available. There is no contractual relationship with users of this website.\n\n" +
          "We accept no liability for any loss or damage caused by using this website. The exclusion of liability does not apply where the provisions of the German Civil Code (BGB) on liability in case of breach of official duty are applicable (§ 839 of the BGB). We accept no liability for any loss or damage caused by malware when accessing or downloading data or the installation or use of software from this website.\n\n" +
          "Where necessary in individual cases: the exclusion of liability does not apply to information governed by the Directive 2006/123/EC of the European Parliament and of the Council. This information is guaranteed to be accurate and up to date.",
      },
      {
        heading: "Links",
        body:
          "Our own content is to be distinguished from cross-references (“links”) to websites of other providers. These links only provide access for using third-party content in accordance with § 8 of the German telemedia act (TMG). Prior to providing links to other websites, we review third-party content for potential civil or criminal liability. However, a continuous review of third-party content for changes is not possible, and therefore we cannot accept any responsibility. For illegal, incorrect, or incomplete content, including any damage arising from the use or non-use of third-party information, liability rests solely with the provider of the website.",
      },
    ],
  },
  info: {
    title: "About Hestia",
    backToHome: "Back to homepage",
    p1: "Hestia is an AI research initiative at the Chair of Applied Educational Technologies at the Technical University of Munich (TUM), developing tools that help university instructors design better teaching with the support of Large Language Models (LLMs). The project responds to a simple reality: professors have little time for teaching preparation, so well-established practices that improve learning are often underused as a result. Hestia's tools aim to make sound didactic design faster and more accessible.",
    p2: "The initiative includes three tools. LearningGoalHub helps instructors understand, design, and communicate the learning goals of their courses. ExamLense evaluates exams by benchmarking how well AI performs on them, helping instructors see which assessments are vulnerable to AI-assisted completion. Workshopper helps new instructors derive concrete, didactically grounded teaching units — timetable and editable slides included — from their learning goals.",
    p3: "Together, these tools support instructors across the course design process, from setting learning goals to preparing sessions and testing assessments.",
  },
  privacy: {
    title: "Privacy Policy",
    backToHome: "Back to homepage",
    intro:
      "The Technical University of Munich (TUM) takes the protection of personal data seriously " +
      "and relies on secure, encrypted communication (e.g. HTTPS with a TUM certificate, TLS 1.2 or higher, " +
      "HSTS). Within the Hestia research and teaching initiative we process personal data on this " +
      "website and in the Hestia tools (ExamLense, LearningGoalHub, Workshopper) in compliance with " +
      "applicable data protection law. Unless stated otherwise, the legal basis is Art. 6(1)(e) " +
      "GDPR in conjunction with Art. 4(1) BayDSG (performance of a task in the public interest); " +
      "Art. 84 of the Bavarian Higher Education Innovation Act (BayHIG) applies in addition. " +
      "Publisher details are additionally available in the Imprint.",
    sections: [
      {
        heading: "Controller",
        body:
          "Prof. Dr. Stephan Krusche\n" +
          "krusche(at)tum.de\n" +
          "+49 89 289 18233\n\n" +
          "Technical University of Munich\n" +
          "TUS1322 Professorship for Applied Education Technologies (Prof. Krusche)\n" +
          "Boltzmannstr. 3/I, 85748 Garching b. München",
      },
      {
        heading: "Data Protection Officer",
        body:
          "The Data Protection Officer of the Technical University of Munich\n" +
          "Postal address: Arcisstrasse 21, 80333 Munich\n" +
          "Telephone: 089/289-17052\n" +
          "Email: beauftragter(at)datenschutz.tum.de",
      },
      {
        heading: "Purposes and legal bases of processing",
        body:
          "The purpose of processing is to fulfil the public tasks assigned to us in research and " +
          "teaching and to provide the Hestia tools. Unless stated otherwise, the legal basis is " +
          "Art. 6(1)(e) GDPR in conjunction with Art. 4(1) BayDSG and Art. 84 BayHIG (performance " +
          "of a task in the public interest). This also applies to the processing of your content " +
          "in the tools, including AI-assisted processing via TUM's own Logos service, as it is " +
          "part of our public task in teaching. Only for voluntary additional features " +
          "(newsletter, material donation, use of external commercial language models) do we " +
          "process data on the basis of your consent (Art. 6(1)(a) GDPR). Consents given are " +
          "logged as proof (Art. 7(1) GDPR).",
      },
      {
        heading: "Recipients of personal data",
        body:
          "The technical operation of the servers takes place within TUM (Professorship for Applied " +
          "Education Technologies; servers under *.aet.cit.tum.de). The data is backed up daily; " +
          "the backups are stored encrypted on TUM servers and do not leave TUM.\n\n" +
          "For the AI-assisted features, content is processed via the Logos service, which is also " +
          "operated by the Professorship for Applied Education Technologies on TUM infrastructure. " +
          "Content is transmitted to external, commercial language-model providers only if you " +
          "separately consent to this (see “AI-assisted processing”). Further recipients are the " +
          "newsletter service (Listmonk) and the material storage (Nextcloud), each on TUM " +
          "infrastructure. No transfer to other third parties takes place unless required by law.",
      },
      {
        heading: "Transfer to third countries",
        body:
          "Where you have consented to the use of external providers that process data in the USA " +
          "(see “AI-assisted processing”), personal data is transferred to a third country. The transfer " +
          "is safeguarded by appropriate guarantees within the meaning of Art. 44 et seq. GDPR – in " +
          "particular an adequacy decision of the European Commission (EU-U.S. Data Privacy " +
          "Framework) where the provider is certified, otherwise EU standard contractual clauses. " +
          "Access by authorities in third countries cannot be entirely ruled out.",
      },
      {
        heading: "Storage period",
        body:
          "Personal data is stored only as long as necessary to fulfil our tasks, taking statutory " +
          "retention periods into account. Account data is stored for the duration of use and " +
          "deleted on request. User accounts, including their content, are deleted automatically " +
          "after one year of inactivity: after 300 and after 350 days without sign-in we record a " +
          "warning that you see at your next sign-in, and after 365 days the account is deleted. " +
          "Signing in again resets the period. Uploaded teaching material (see “Donating material”) " +
          "is exempt from this: it is stored for at most three years from the upload and deleted " +
          "immediately when you withdraw your consent. Reports sent with the feedback button are " +
          "deleted after two years (see “Feedback from the tools”). Server log files are automatically deleted " +
          "after 90 days at most (see “Logging”). Deleted data is removed from all backups no later " +
          "than 45 days after deletion.",
      },
      {
        heading: "Your rights",
        body:
          "As a data subject you have the following rights:\n\n" +
          "• Access (Art. 15 GDPR)\n" +
          "• Rectification (Art. 16 GDPR)\n" +
          "• Erasure or restriction of processing (Art. 17, 18 GDPR)\n" +
          "• Data portability (Art. 20 GDPR), where applicable\n" +
          "• Withdrawal of consent with effect for the future (Art. 7(3) GDPR)\n\n" +
          "Where processing is based on Art. 6(1)(e) GDPR, you have the right to object at any time, " +
          "on grounds relating to your particular situation (Art. 21 GDPR). To exercise your " +
          "rights, please use the controller contact details above.",
      },
      {
        heading: "Right to lodge a complaint with the supervisory authority",
        body:
          "You have the right to lodge a complaint with the Bavarian State Commissioner for Data " +
          "Protection:\n\n" +
          "Postal address: Postfach 22 12 19, 80502 Munich\n" +
          "Address: Wagmüllerstrasse 18, 80538 Munich\n" +
          "Telephone: 089 212672-0\n" +
          "Email: poststelle(at)datenschutz-bayern.de\n" +
          "https://www.datenschutz-bayern.de/",
      },
      {
        heading: "Technical implementation",
        body:
          "The Hestia web servers are operated within TUM (Professorship for Applied Education " +
          "Technologies). The personal data you transmit when visiting is processed on these " +
          "servers.",
      },
      {
        heading: "Logging",
        body:
          "When you access our web pages, your browser transmits data to our web servers, which is " +
          "temporarily recorded in a log file:\n\n" +
          "• IP address of the requesting computer\n" +
          "• Date and time of access\n" +
          "• Name, URL and amount of data transferred of the retrieved file\n" +
          "• Access status (e.g. transferred, not found)\n" +
          "• Browser and operating system identification data (if transmitted)\n" +
          "• Referrer website (if transmitted)\n\n" +
          "The analysis serves to detect and defend against attacks and for error analysis. " +
          "Storage period: log files are automatically deleted after 90 days at most, unless needed to " +
          "investigate a specific security incident.",
      },
      {
        heading: "Cookies and local storage",
        body:
          "Hestia uses only technically necessary cookies and local storage:\n\n" +
          "• Login/session cookie: to maintain your login session; deleted after logout or " +
          "expiry.\n" +
          "• Language and theme preference: stored in your browser’s local storage (localStorage: " +
          "hestia-language, hestia-theme).\n\n" +
          "No cookies are used for tracking or advertising. Technically necessary cookies do not " +
          "require consent (§ 25 (2) no. 2 TDDDG).",
      },
      {
        heading: "Fonts",
        body:
          "The fonts used are served locally from our own server (self-hosting). No connection is " +
          "made to external providers such as Google Fonts, so your IP address is not transmitted " +
          "to third parties.",
      },
      {
        heading: "Sign-in (Shibboleth / DFN-AAI)",
        body:
          "The Hestia tools are publicly reachable; using them requires signing in. Sign-in is " +
          "handled via Shibboleth (SAML). Members of TUM sign in with their TUM account. Sign-in " +
          "for members of other institutions via the higher-education federation DFN-AAI is " +
          "prepared and will be enabled step by step.\n\n" +
          "Authentication takes place exclusively at your home institution; we never learn your " +
          "password. Depending on its configuration, your home institution transmits the attributes " +
          "required for operation, in particular a (possibly pseudonymous) user identifier, name, " +
          "email address and your institution. In the user account we store the identifier, name " +
          "and institution so we can associate your content with you; the email address only for " +
          "the duration of the session.\n\n" +
          "Storage period: account data is stored for the duration of use and deleted on request, " +
          "unless statutory retention periods apply. After one year of inactivity the account is " +
          "deleted automatically (see “Storage period”).",
      },
      {
        heading: "Processing of your content in the tools",
        body:
          "In the tools you upload or enter content:\n\n" +
          "• ExamLense: uploaded exams (e.g. PDF), the tasks and model solutions derived from " +
          "them, and the performance assessment of the language models, i.e. how well the AI " +
          "solves the tasks. These are not assessments of students; no student grades are " +
          "processed in the system.\n" +
          "• LearningGoalHub: uploaded teaching materials (e.g. slides, module descriptions) and " +
          "the learning goals extracted from them.\n" +
          "• Workshopper: entered learning goals and parameters, uploaded materials, and the " +
          "generated handouts and slides.\n\n" +
          "This content is stored on TUM servers and processed with AI assistance (see " +
          "“AI-assisted processing”). Please do not upload personal data of third parties (e.g. " +
          "names or student ID numbers) or confidential content; anonymise or redact such " +
          "information beforehand.",
      },
      {
        heading: "AI-assisted processing",
        body:
          "The tools offer AI-assisted features. The content required for the respective request " +
          "is processed by language models:\n\n" +
          "a) Default – Logos (TUM): open-weight models via the Logos service, which the " +
          "Professorship for Applied Education Technologies operates itself on TUM servers. The " +
          "content does not leave TUM infrastructure. Legal basis: Art. 6(1)(e) GDPR in " +
          "conjunction with Art. 4(1) BayDSG and Art. 84 BayHIG.\n\n" +
          "b) Optional – external, commercial providers with transfer to the USA:\n" +
          "• Google (Gemini) – Google Ireland Ltd. / Google LLC, USA\n" +
          "• OpenAI (ChatGPT) – OpenAI, USA\n" +
          "• Anthropic (Claude) – Anthropic PBC, USA\n\n" +
          "These external services are only used if you separately consent beforehand (opt-in, " +
          "Art. 6(1)(a) GDPR). Without this consent no content is transmitted to external " +
          "providers; the tools then use Logos exclusively. Your consent is logged and can be " +
          "withdrawn at any time with effect for the future. For safeguards on the third-country " +
          "transfer, see “Transfer to third countries”. " +
          "Depending on the provider and plan, it cannot be ruled out that transmitted content is " +
          "processed further. Therefore do not transmit confidential or personal data that is not " +
          "necessary for the request.",
      },
      {
        heading: "Usage data of the AI features",
        body:
          "For every AI job and every call to a language model we store usage data: your user " +
          "account, the course, the tool and the purpose, provider and model, the number of tokens " +
          "processed and the time. The content of your requests is not part of it.\n\n" +
          "We use this data for operation (quotas, cost control) and for research in the Hestia " +
          "research project, to understand how the tools are used in course development. For the " +
          "research we analyse it without the account identifier; results are published only in " +
          "aggregated or anonymised form. The data is not used to monitor your performance or " +
          "behaviour. Logos stores only the model, token count and time of each call, without a " +
          "user identifier, for operation and billing. Legal basis: Art. 6(1)(e) GDPR in " +
          "conjunction with Art. 4(1) and Art. 25 BayDSG and Art. 84 BayHIG.\n\n" +
          "Storage period: as long as your account exists. When the account is deleted, the link " +
          "between the usage data and your account is removed.",
      },
      {
        heading: "Feedback from the tools",
        body:
          "With the feedback button in the tools you can ask for a feature or report a bug. We " +
          "store your text, the kind of report, your user account, the tool, the page (without " +
          "parameters), the course if there is one, your browser's identifier (user agent) and the " +
          "time. We store an e-mail address only if you enter one yourself because you want an " +
          "answer. Only the platform administrators read the reports; they are not passed on to " +
          "other services automatically. Reports may lead to public tasks in the code repository, " +
          "without personal data. Legal basis: Art. 6(1)(e) GDPR in conjunction with Art. 4(1) " +
          "BayDSG; for the e-mail address your consent (Art. 6(1)(a) GDPR), which you give by " +
          "entering it and can withdraw at any time.\n\n" +
          "Storage period: the e-mail address is deleted as soon as the report has been dealt with " +
          "and closed, the report itself two years after it was sent. When your account is " +
          "deleted, the link between the report and the account is removed.",
      },
      {
        heading: "Newsletter",
        body:
          "For the newsletter you provide your email address. We use the double opt-in procedure: " +
          "after signing up you receive a confirmation email; only after confirming do we add you " +
          "to the list. Sending is handled via the Listmonk software on TUM infrastructure. Legal " +
          "basis: your consent (Art. 6(1)(a) GDPR). You can unsubscribe at any time via the link in " +
          "every email and withdraw your consent with effect for the future.",
      },
      {
        heading: "Donating material",
        body:
          "You may voluntarily provide us with teaching materials for evaluation and research. " +
          "Uploads go through the Hestia tools after signing in (upload page) or, " +
          "without a login, to a Nextcloud instance on TUM infrastructure. For uploads in Hestia " +
          "we store your identifier from the sign-in, a contact address you may provide, the " +
          "uploaded files, your consents with their time and the version of the terms of use you " +
          "accepted. Use for research and publication in a replication package are separate, " +
          "voluntary consents. You decide yourself which materials to share. Publication in the sense of open science only takes place with " +
          "your consent. Legal basis: your consent (Art. 6(1)(a) GDPR). Please do not upload " +
          "unnecessary personal data of third parties.",
      },
      {
        heading: "Contact by email",
        body:
          "If you contact us by email (e.g. to request an “exam check”), we process the data you " +
          "provide to handle your request. Legal basis: Art. 6(1)(e) GDPR or your consent " +
          "(Art. 6(1)(a) GDPR). The data is deleted once it is no longer needed.",
      },
    ],
  },
};
