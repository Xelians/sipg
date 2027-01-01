# Notes de version

## 1.58

### À vérifier avant la mise à jour

* **Formats identifiés** : certains fichiers sont identifiés avec un format plus précis qu'en version 1.57. Une photo avec des
  métadonnées Exif 2.2 donne par exemple `x-fmt/391` au lieu de `fmt/41`, un son PCM `fmt/141` au lieu de `fmt/6`, et un
  GeoTIFF `fmt/155` au lieu de `fmt/353`. Un filtre qui n'accepte que le format générique doit accepter aussi le format précis.
* **Résultats multiples** : `DroidUtils.matchBinarySignatures` ne renvoie plus les formats génériques d'un fichier en plus de
  son format précis.

### Corrections

* **Priorités PRONOM** : l'identification s'arrêtait au premier format trouvé pour l'extension, même si PRONOM donne la priorité
  à un autre format qui correspond aussi. Elle retient maintenant le format prioritaire, avec ou sans extension.
* Un fichier ZIP ou OLE2 est aussi analysé par les signatures de conteneur lorsque son format générique n'est pas le premier
  trouvé.

## 1.57

### Performances

* **Identification des formats** : l'identification d'un fichier volumineux dont l'extension est connue est plus rapide,
  notamment celle d'un PDF qui n'est ni un PDF/A, ni un PDF/X, ni un PDF/E. Le fichier n'est plus relu en entier pour chacun de
  ces profils : une seule lecture écarte ceux dont le marqueur est absent. DROID décide toujours pour les autres, et les
  formats trouvés sont les mêmes qu'avec la version 1.56.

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
