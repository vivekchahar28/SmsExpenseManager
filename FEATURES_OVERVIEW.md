# ExpenseApp Current Changes & Features Overview

This document provides a holistic summary of the recent features and improvements implemented in the ExpenseApp codebase to handle filters, new transaction categories, duplicate detection, and promotional SMS identification.

## 1. Advanced Filtering & Sorting
The user interface in `MainActivity.kt` has been significantly upgraded to allow flexible data navigation:
- **Category Filtering**: A scrollable category pill list allows filtering expenses exclusively by specific domains (e.g., Food, Flat, Leisure).
- **Date Filtering**: Users can filter transactions by predefined date windows ("Today", "Yest", "7 Days", "30 Days", "This Month", "Last Month") or select a custom date range using a new `DatePickerDialog`.
- **Sorting Options**: Expenses can be sorted within the active filters:
  - **Date ↓** (Default: newest first)
  - **Amount ↓** (Largest expenses first)
  - **Amount ↑** (Smallest expenses first)

## 2. New Category: Flat/Society Payments
A new category explicitly designed for housing and flat-related expenses has been introduced:
- **Parsing**: `ExpenseParser.kt` now supports the `"Flat"` category, detecting keywords like *"flat payment"*, *"flat maint"*, *"society maintenance"*, *"sinking fund"*, and more.
- **UI Tracking**: Represented with the `🏢` icon and filterable directly from the main dashboard.

## 3. Intelligent Duplicate Detection (Needs Review)
To keep the dashboard clean and accurate, especially when banks send pre-authorization SMS (e.g., *"it will be billed"*) followed by final debit confirmations:
- **`DuplicateExpenseDetector.kt`**: A new logic engine compares transactions by looking at:
  - **Date Proximity**: Checks if transactions occurred within 1 to 5 days of each other.
  - **Amount Similarity**: Checks if amounts are functionally identical (within 2% deviation or a flat ₹10 difference).
  - **Context Similarity**: Tokenizes SMS raw bodies, removes stopwords, and calculates text overlap based on Jaccard similarity and substring analysis.
- **UI Highlights**: Suspicious duplicate pairs are internally flagged, and can be viewed via the **"Needs Review"** filter toggle. In the UI, they appear with a distinct dark amber/brown background (`#3E2C1C`), amber text (`#FFD166`), and explicitly read **"Review"** so the user can easily merge or delete them.

## 4. Promotional & Marketing SMS Detection
To reduce noise from non-transactional marketing messages:
- **`PromotionalDetector.kt`**: A new heuristic-driven object identifies promotional SMS traffic.
  - **Content Detection**: Checks for strong promotional phrases (*"special package"*, *"exclusive offer"*, *"free trial"*) and weak phrases in conjunction with the absence of transactional markers (like *"debited"*, *"spent"*).
  - **Sender Signatures**: Extracts promotional patterns from sender addresses (e.g., matching common Indian DLT operator prefixes incorporating the character "P" like `AD-PROMO`, or sender names containing `OFFER`, `DEAL`).
- **UI Highlights**: Promoted transactions are marked explicitly with a **"Promotional"** tag and are assigned a distinct dark purple background (`#2C2445`) for visual differentiation without taking focus away from actual expenses.

## 5. UI/UX Changes (Detailed vs. Neat Mode)
- The app header now includes a toggle (`👓` vs `🕶️`) to switch between **Detailed Mode** (shows AI categories, payment sources, tags, dates, and times) and **Neat Mode** (compact layout focusing purely on category, amount, and critical tags).

---
These enhancements collectively make the SMS parsing more robust, reduce duplicate entry inflation, provide intelligent flagging for marketing spam, and drastically improve the user's ability to locate and analyze specific chunks of their spending.
