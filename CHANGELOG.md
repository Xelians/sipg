# Notes de version

## 1.58

### À vérifier avant la mise à jour

Le code écrit pour la version 1.56 compile sans modification, et les manifestes sont les mêmes. Les points suivants changent :

* **Fichiers stockés sans compression** : un fichier déjà compressé (jpeg, pdf, mp4...) est placé tel quel dans l'archive ZIP, avec la
  méthode `STORED`. Vérifier que le destinataire accepte ces entrées. Sinon, l'option `storeCompressed(false)` des
  configurations compresse tous les fichiers, comme auparavant.
* **Écriture en échec** : elle ne laisse plus d'archive incomplète. Pendant l'écriture, l'archive porte un nom temporaire
  (`sipg-*.tmp`) dans le même répertoire. Comme auparavant, une archive du même nom est supprimée avant l'écriture.
* **Classes dérivées d'`ArchiveUnit`** : les listes protégées (`titles`, `tags`, `agents`...) sont immuables tant qu'elles sont
  vides. Une classe dérivée qui les modifie directement doit passer par les méthodes `addTitle`, `addTag`, `addAgent`...
  Sinon, une `UnsupportedOperationException` est levée à l'exécution.
* **Option `useMemory`** : elle ne garde plus toute l'archive en mémoire, mais jusqu'à 10 Mo par thread au lieu de 1 Mo.
* **Option `thread`** : elle s'applique aussi à la validation, qui vérifie les empreintes en parallèle. Le thread appelant compte
  parmi les threads.

### Nouveautés

* **Identification des formats** : elle accepte les fichiers de tout système de fichiers Java, par exemple un fichier en mémoire
  (jimfs) ou l'entrée d'une archive ZIP ouverte avec `FileSystems`. Auparavant, seuls les fichiers du disque étaient acceptés.
  Hors du disque, un fichier de plus de 16 Mo ou un conteneur OLE2 (doc, xls, msg...) est copié dans un fichier temporaire,
  supprimé aussitôt après.
* **Erreurs de lecture** : un fichier qui ne peut pas être lu jusqu'au bout provoque une `SipException`. L'erreur pouvait
  passer inaperçue et donner un format inconnu ou erroné.
* **Option `storeCompressed`** : voir ci-dessus. Elle est activée par défaut.
* **Option `executor`** : l'application peut fournir l'exécuteur des tâches, et le partager entre plusieurs écritures ou
  validations. SipG ne l'arrête jamais.

### Corrections

* **Archive ZIP endommagée** : l'identification d'un fichier ZIP, docx, xlsx ou odt dont l'index est abîmé pouvait ne jamais
  se terminer. Le fichier garde maintenant son format générique.
* **FNTC** : les threads créés par chaque écriture n'étaient jamais arrêtés. Ils s'accumulaient et empêchaient l'application de
  se terminer.

### Performances

* Les fichiers volumineux sont lus par blocs plus grands, ce qui accélère leur identification.
* **Écriture** : chaque fichier est lu une seule fois pour calculer son empreinte et l'ajouter à l'archive, qui n'est plus
  écrite deux fois. Seul un fichier de plus de 1 Mo stocké sans compression est relu.
* **Validation** : les empreintes sont calculées en parallèle. Les évènements et les erreurs gardent l'ordre du manifeste.
* **Dates** : leur conversion est beaucoup plus rapide, ce qui se voit sur les archives de plusieurs milliers d'unités.
* **Identification des formats** : un fichier volumineux dont l'extension est absente ou erronée est identifié plus vite. Les
  formats trouvés sont les mêmes.
* **Mémoire** : une unité d'archive occupe moins de mémoire, et seules les versions du SEDA utilisées sont chargées.

## 1.57

### Performances

* **Identification des formats** : l'identification d'un fichier volumineux dont l'extension est connue est plus rapide,
  notamment celle d'un PDF qui n'est ni un PDF/A, ni un PDF/X, ni un PDF/E. Le fichier n'est plus relu en entier pour chacun de
  ces profils : une seule lecture écarte ceux dont le marqueur est absent. DROID décide toujours pour les autres, et les
  formats trouvés sont les mêmes qu'avec la version 1.56.
  En contrepartie, l'identification d'un PDF/A-1 volumineux est plus lente si ses métadonnées sont à la fin du fichier.

## 1.56

### À vérifier avant la mise à jour

Le code écrit pour la version 1.55 compile sans modification, mais le contenu des archives change sur les points suivants :

* **Fractions de seconde** : elles sont désormais écrites dans les manifestes lorsque la date en comporte, par exemple avec
  `LocalDateTime.now()`. Pour les éviter, tronquer la date à la seconde.
* **Signature sans empreinte** : l'empreinte écrite est celle de l'objet signé, calculée par SipG. La version 1.55 écrivait une
  empreinte vide. Si l'empreinte ne peut pas être déterminée (objet physique seul, ou plusieurs objets binaires sans
  BinaryMaster), l'archive est refusée en mode strict. En mode non strict, l'empreinte reste vide.
* **HoldReason** : en SEDA v2.2 et v2.3, l'élément contient la raison du gel. Il contenait par erreur le propriétaire du gel
  (`HoldOwner`). Les archives générées avec une version antérieure sont concernées par ce défaut.
* **Champs obligatoires** : lorsque l'archive est validée, les champs obligatoires des signatures, des agents et des évènements
  sont contrôlés avant l'écriture. Les règles sont celles des schémas SEDA, seuls les messages d'erreur changent.

### Nouveautés

* **Dates avec décalage horaire** : les dates et heures du modèle acceptent un `OffsetDateTime`, avec des méthodes dédiées
  (`setOffsetSigningTime`, `withOffsetDateTime`, `addOffsetCustodialItem`...). Les accesseurs `getOffsetSigningTime` et
  équivalents renvoient la date avec son décalage, ou `null` s'il n'est pas connu. Un décalage que XML ne sait pas
  représenter est converti en UTC.
* **Objet signé** : `Signature.setSignedObject` désigne l'objet d'une autre unité d'archive (SEDA v2.1 et v2.2).
* **SigningInformation en SEDA v2.2** : l'élément, toléré par le schéma de Vitam, est écrit si l'option
  `seda22SigningInformation` de `SedaConfigBuilder` est activée. Elle est désactivée par défaut.
* **SigningInformation.Extended** : le bloc libre est ajouté au modèle et écrit en SEDA v2.3, ainsi qu'en SEDA v2.2 avec
  l'option précédente. En SEDA JSON, il est écrit si l'option `signingInformationExtended` de `SedaJsonConfigBuilder` est
  activée. Elle est désactivée par défaut, car les versions antérieures du schéma SEDA JSON 2.0 refusent ce bloc.
* **Document signé** : `SigningInformation.getSignedDocumentReferences` accepte des unités d'archives, sans avoir à connaître
  leurs identifiants XML.
* **Éléments omis** : l'option `omissionListener` permet de connaître les éléments du modèle qui ne sont pas écrits dans
  l'archive, avec l'unité d'archive concernée.
* **Localisation des erreurs** : les messages donnent l'identifiant et le titre de l'unité d'archive en cause, y compris pour
  les erreurs de validation XSD. L'exception `ArchiveUnitException` donne accès à l'unité.

### Corrections

* Un élément `SigningInformation` vide n'est plus écrit en SEDA v2.3 et en SEDA JSON.
* Le bloc `Management` n'est plus perdu lorsque l'unité d'archive ne comporte que des règles de gel (SEDA v2.2 et v2.3) ou
  qu'un journal (SEDA v2.1 et v2.2).
* La Javadoc de `SedaConfigBuilder.strict` indique la bonne valeur par défaut (`true`).

### Limite connue

* `NeedAuthorization` n'est pas écrit en SEDA v2. Son omission est signalée à l'écouteur des éléments omis.
