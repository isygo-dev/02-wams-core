# Plan — fiabilisation et évolution du stockage DMS

## Objectif

Fiabiliser la gestion documentaire DMS (stockage local ou SMS), réduire les transferts mémoire inutiles, clarifier les contrats API et permettre au client DMS d’obtenir une URL pré-signée SMS pour télécharger un document sans faire transiter son contenu par DMS.

Ce document est un plan uniquement : aucun code applicatif n’est modifié à cette étape.

## État observé

- `03-dms-starter-parent/.../LinkedFileService` choisit globalement le backend via `app.dms.local-storage`. Les mêmes opérations utilisent ensuite ce réglage sans enregistrer le backend ni la clé d’objet employée pour chaque document.
- L’upload lit tout le fichier en mémoire (`readAllBytes`) pour calculer CRC16/CRC32 avant de le transmettre au système local ou à SMS. Le téléchargement distant est proxifié par SMS, puis le client Vaadin relit le contenu en mémoire.
- `SmsStorageLinkedFileService` hérite déjà de `ObjectStorageServiceApi`. SMS expose des contrats GET et POST `/presignedUrl` ; le POST accepte `PresignedUrlRequestDto` et renvoie `PresignedUrlDto`. Le DMS n’expose aucun endpoint correspondant et son UI télécharge via `/download`.
- Les clés d’objet distantes sont construites à partir du chemin et du nom d’origine. `renameFile` ne renomme que la métadonnée DMS : après renommage, les opérations SMS utilisent le nouveau nom et risquent de ne plus retrouver l’objet. Le stockage local, lui, utilise `code.extension`.
- Le chemin local d’upload est construit à partir de la configuration, du tenant et du chemin fourni, sans normalisation ni contrôle de confinement équivalent à celui du chemin de suppression.
- L’upload distant remplace les séparateurs système par `#`, alors que les chemins persistés et les chemins reçus par SMS doivent rester cohérents entre systèmes d’exploitation.
- La recherche de doublons charge toutes les versions du même nom et compare avec le dernier élément, alors que le dépôt trie par date décroissante. Le calcul du CRC nécessite par ailleurs de matérialiser tout le fichier.
- `searchByTags` et `searchByCategories` renvoient des listes non paginées ; les requêtes sans filtre peuvent donc charger tous les documents d’un tenant.
- Les endpoints mutatifs de renommage sont déclarés en GET. Le contrat commun de téléchargement annonce `multipart/form-data`, qui n’est pas le type de réponse attendu pour un téléchargement.
- `document-service.yml` configure le mode local/distant et le répertoire d’upload, mais ne configure pas encore l’usage ou l’expiration des URLs pré-signées. Les clés Springdoc de ce fichier semblent également écrites sous une forme non standard et sont à vérifier lors de l’étape de configuration.

## Décisions de périmètre à confirmer avant l’implémentation

1. **URLs pré-signées** : le périmètre retenu comprend le téléchargement GET ainsi que l’upload direct PUT/multipart, avec création/finalisation explicites des métadonnées, validation du contenu et annulation des transferts incomplets.
2. **Comportement UI** : conserver les flux proxifiés existants comme solution de repli et compatibilité, notamment pour le stockage local et les clients existants ; utiliser le transfert direct SMS uniquement quand le fichier est distant et que l’option est activée.
3. **Changement de backend** : choisir entre figer le backend par déploiement tant que des fichiers existent, ou mémoriser le backend et la clé de stockage par document. La recommandation est de les mémoriser, afin qu’un changement de configuration n’oriente pas les anciens documents vers le mauvais stockage.
4. **Compatibilité API** : ajouter les nouveaux contrats sans casser les clients existants ; les routes mutatives en GET pourront être dépréciées, puis retirées dans une évolution versionnée distincte.

## Plan d’exécution

### Étape 1 — Stabiliser les identifiants de stockage et les frontières de chemin

- Introduire une représentation persistée et indépendante du nom affiché pour le backend et la clé d’objet. Pour les enregistrements existants, conserver une stratégie de lecture compatible avec les clés historiques SMS (`path` + nom d’origine) et avec les chemins locaux actuels (`code.extension`).
- Définir une normalisation unique des chemins avant tout appel SMS ; ne pas dépendre de `File.separator` pour un protocole réseau.
- Normaliser les chemins locaux, vérifier qu’ils restent sous le répertoire du tenant après résolution, et appliquer la même règle à l’upload, au téléchargement et à la suppression.
- Rendre le renommage purement métadonnée en conservant la clé physique immuable. Ne pas tenter une opération de renommage SMS inexistante.
- Revoir l’upsert par code pour préserver l’isolation tenant et les contraintes de version.

**Fichiers principalement concernés**

- `01-dms-jpa/src/main/java/eu/isygoit/model/LinkedFile.java`
- `01-dms-jpa/src/main/java/eu/isygoit/repository/LinkedFileRepository.java`
- `03-dms-starter-parent/src/main/java/eu/isygoit/service/impl/LinkedFileService.java`
- scripts de migration de schéma existants, à identifier avant d’ajouter des colonnes
- tests existants de `LinkedFileService`

**Validation attendue**

- Les fichiers historiques restent téléchargeables et supprimables après mise à niveau.
- Un chemin relatif contenant `..`, un chemin absolu ou un chemin encodé ne peut pas sortir du répertoire tenant.
- Un renommage ne casse ni le téléchargement ni la suppression du contenu distant.
- Une modification de configuration de backend ne rend pas les anciens documents inaccessibles si le stockage par document est retenu.

### Étape 2 — Réduire les coûts et corriger la déduplication

- Remplacer le chargement complet en mémoire par un calcul de CRC sur flux lorsque les helpers et l’API du multipart le permettent ; transmettre les données sans créer une seconde copie complète en mémoire.
- Corriger la sélection de la version la plus récente en utilisant l’ordre de tri explicite du dépôt, et éviter de charger toutes les versions si une requête ciblée suffit.
- S’assurer que les fichiers vides, les noms absents et les erreurs d’écriture échouent explicitement avant la persistance de métadonnées.
- Éviter les logs de contenu/tags ou de données inutiles ; conserver des informations de diagnostic sans exposer de détails superflus.

**Fichiers principalement concernés**

- `03-dms-starter-parent/src/main/java/eu/isygoit/service/impl/LinkedFileService.java`
- `01-dms-jpa/src/main/java/eu/isygoit/repository/LinkedFileRepository.java`
- test existant `03-dms-starter-parent/src/test/java/eu/isygoit/service/impl/LinkedFileServiceTest.java`

**Validation attendue**

- Les fichiers volumineux ne sont pas dupliqués intégralement en mémoire par le DMS.
- La règle de déduplication compare le document à la dernière version réellement créée.
- Une défaillance du stockage distant ne crée pas de métadonnée indiquant un upload réussi.

### Étape 3 — Exposer l’URL pré-signée SMS depuis le DMS

- Ajouter un endpoint DMS de génération d’URL de téléchargement basé sur le `code` du document ; résoudre le tenant depuis le contexte authentifié, puis construire la clé à partir des métadonnées persistées (ne pas accepter un chemin ou un tenant arbitraire du client).
- Appeler l’API SMS POST `/presignedUrl` avec `PresignedUrlRequestDto` en méthode GET. Paramétrer l’activation et l’expiration depuis `app.dms` avec validation de plage ; ne jamais dépasser les limites SMS.
- Retourner un contrat documenté contenant l’URL et, si fourni par SMS, les informations de méthode/expiration. Ne pas écrire l’URL complète dans les logs, car elle constitue un jeton temporaire porteur d’accès.
- Refuser l’opération lorsque le document est local ou revenir explicitement au téléchargement proxifié selon l’option de configuration choisie.
- Mettre à jour `LinkedFileCard` pour ouvrir l’URL temporaire côté navigateur si activée ; conserver l’action actuelle de téléchargement en repli et afficher les erreurs via les conventions i18n existantes.
- Documenter que le navigateur accède directement au stockage SMS : vérifier les règles CORS et le comportement de sécurité du fournisseur configuré.

**Fichiers principalement concernés**

- `02-dms-shared/src/main/java/eu/isygoit/api/LinkedFileApi.java`
- contrat de réponse DMS dans `02-dms-shared/src/main/java/eu/isygoit/dto/`
- `03-dms-starter-parent/src/main/java/eu/isygoit/controller/LinkedFileController.java`
- `03-dms-starter-parent/src/main/java/eu/isygoit/service/ILinkedFileService.java`
- `03-dms-starter-parent/src/main/java/eu/isygoit/service/impl/LinkedFileService.java`
- `04-dms-starter-ui/src/main/java/eu/isygoit/ui/dms/views/linkedFile/LinkedFileCard.java`
- ressources `04-dms-starter-ui/src/main/resources/i18n/dms/messages_*.properties`
- `D:\work\isygodev\00-root\01-docker\config-files\document-service.yml`

**Validation attendue**

- Le client DMS ne reçoit une URL que pour un document autorisé dans son tenant.
- Une URL GET expire selon la valeur configurée et n’accorde pas d’accès PUT.
- Les téléchargements locaux et les clients existants utilisant `/download` restent fonctionnels.
- Aucun jeton pré-signé n’est journalisé ; les erreurs SMS sont restituées sans réponse de succès fictive.

### Étape 4 — Ajouter l’upload direct pré-signé vers SMS

**État d’avancement : API serveur en cours.** Les contrats DMS PUT/multipart, les sessions JPA tenant-bound, leur expiration/annulation, la vérification de taille et les sommes CRC à la finalisation sont ajoutés. Le CRC est calculé en relisant le contenu depuis SMS afin de conserver `no-duplicate`. L’intégration navigateur Vaadin et la validation CORS fournisseur restent à faire ; l’upload direct reste donc désactivé par défaut et l’UI conserve le flux proxifié.

- Ajouter un endpoint DMS d’initialisation d’upload qui valide le tenant depuis le contexte authentifié, les métadonnées et les contraintes de fichier ; générer un code/une clé stable avant de demander une URL SMS PUT.
- Pour les fichiers dépassant un seuil configurable ou selon la capacité du fournisseur, orchestrer les routes SMS multipart déjà disponibles : initiation, URLs signées par partie, finalisation et annulation. Ne pas exposer au client un `tenant`, bucket ou objet arbitraire.
- Faire envoyer le contenu directement du navigateur vers le stockage SMS avec les méthodes et en-têtes exigés par `PresignedUrlDto`. Pour Vaadin, définir le contrat entre les endpoints DMS et le composant frontend ; vérifier les règles CORS pour PUT, multipart et les en-têtes ETag.
- Ne marquer le document comme disponible qu’après finalisation réussie et vérification des métadonnées SMS (au minimum présence et taille ; CRC si le fournisseur peut le restituer). Rendre la finalisation idempotente et empêcher la réutilisation d’une session par un autre tenant.
- Prévoir l’expiration/annulation des sessions et le nettoyage des objets ou multipart incomplets lorsqu’une finalisation ou la persistance DMS échoue.
- Garder l’upload multipart actuel en compatibilité ; ne basculer l’UI vers le transfert direct qu’après finalisation bout en bout.

**Fichiers principalement concernés**

- `02-dms-shared/src/main/java/eu/isygoit/api/LinkedFileApi.java` et DTOs de session/résultat d’upload
- `03-dms-starter-parent/src/main/java/eu/isygoit/controller/LinkedFileController.java`
- `03-dms-starter-parent/src/main/java/eu/isygoit/service/ILinkedFileService.java`
- `03-dms-starter-parent/src/main/java/eu/isygoit/service/impl/LinkedFileService.java`
- `03-dms-starter-parent/src/main/java/eu/isygoit/remote/sms/SmsStorageLinkedFileService.java`
- `04-dms-starter-ui/src/main/java/eu/isygoit/ui/dms/views/linkedFile/dialog/UploadLinkedFileDialog.java` et le composant frontend Vaadin nécessaire
- `D:\work\isygodev\00-root\01-docker\config-files\document-service.yml`

**Validation attendue**

- Un fichier uploadé par PUT direct et par multipart n’est pas publié dans les listes avant finalisation.
- Une session expirée, annulée, répétée ou utilisée depuis un autre tenant ne peut pas finaliser un document.
- Les fichiers locaux et les clients existants continuent d’utiliser l’upload proxifié.

### Étape 5 — Clarifier et optimiser les API documentaires

- Introduire pagination et tri explicites pour les listes de documents et les recherches ; conserver une limite par défaut/maximale et documenter le comportement des filtres vides.
- Corriger les métadonnées OpenAPI des réponses de téléchargement et documenter le nouveau contrat de lien temporaire.
- Remplacer les mutations GET par des verbes HTTP adaptés sur de nouvelles routes compatibles avec une version d’API, puis marquer les anciennes routes comme dépréciées.
- Appliquer validation de requête aux champs du DTO upload et aux noms/chemins, sans confondre nom de présentation et clé physique.
- Uniformiser les codes d’erreur pour document absent, requête invalide et indisponibilité SMS.

**Fichiers principalement concernés**

- `02-dms-shared/src/main/java/eu/isygoit/api/LinkedFileApi.java`
- `03-dms-starter-parent/src/main/java/eu/isygoit/controller/LinkedFileController.java`
- `01-dms-jpa/src/main/java/eu/isygoit/repository/LinkedFileRepository.java`
- DTOs de requête/réponse DMS et `DmsExceptionHandler`
- `D:\work\isygodev\00-root\01-docker\config-files\document-service.yml`

**Validation attendue**

- Les anciennes routes conservent leur comportement pendant la période de compatibilité.
- Les nouveaux endpoints sont documentés et paginent de façon déterministe.
- Le fichier YAML de configuration est chargé avec les propriétés attendues, notamment `springdoc`.

### Étape 6 — Fermer les écarts de compatibilité et documenter les options

- Vérifier la configuration locale/distance, les valeurs par défaut et le comportement en l’absence du service SMS.
- Décrire les options de stockage, les clés historiques, la durée de vie des URLs, les exigences CORS et la migration de schéma dans la documentation DMS existante.
- Mettre à jour uniquement les tests déjà présents si une assertion devient obsolète ; aucun nouveau test automatisé n’est créé dans le cadre du rôle développeur du dépôt.
- Faire exécuter par l’humain les tests/build Maven des modules concernés et vérifier manuellement local/SMS, changement de nom, expiration de lien et accès inter-tenant.

## Ordre recommandé

Exécuter les étapes 1 et 2 avant l’activation des URLs pré-signées, car leur sécurité et leur disponibilité dépendent d’une clé de stockage stable et d’une résolution correcte du tenant. L’étape 3 (téléchargement direct) peut être livrée avec un paramètre désactivé par défaut. L’étape 4 (upload direct) doit rester désactivée pour l’UI jusqu’à ce que finalisation, reprise/annulation et contrôle des métadonnées fonctionnent de bout en bout. Les changements API plus larges de l’étape 5 doivent rester compatibles.

## Hors périmètre de la première livraison

- Suppression ou renommage physique des objets historiques.
- Changement de fournisseur SMS ou ajout d’une dépendance Maven.
