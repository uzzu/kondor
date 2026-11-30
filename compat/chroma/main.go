package main

import (
	"encoding/json"
	"fmt"
	"os"
	"sort"
	"strings"

	"github.com/alecthomas/chroma/v2"
	"github.com/alecthomas/chroma/v2/formatters/html"
	"github.com/alecthomas/chroma/v2/lexers"
	"github.com/alecthomas/chroma/v2/styles"
)

func main() {
	switch os.Args[1] {
	case "styles":
		types := []int{}
		for t := range chroma.StandardTypes {
			types = append(types, int(t))
		}
		sort.Ints(types)
		f := html.New(html.TabWidth(4), html.WithClasses(false), html.LineNumbersInTable(true))
		for _, t := range types {
			var sb strings.Builder
			it := chroma.Literator(chroma.Token{Type: chroma.TokenType(t), Value: "x"})
			if err := f.Format(&sb, styles.Get(os.Args[2]), it); err != nil {
				panic(err)
			}
			fmt.Printf("%s\t%d\t%s\n", chroma.TokenType(t).String(), t, sb.String())
		}
	case "tokens":
		lexer := lexers.Get(os.Args[2])
		lexer = chroma.Coalesce(lexer)
		b, _ := os.ReadFile(os.Args[3])
		it, err := lexer.Tokenise(nil, string(b))
		if err != nil {
			panic(err)
		}
		var res [][2]string
		for t := it(); t != chroma.EOF; t = it() {
			res = append(res, [2]string{t.Type.String(), t.Value})
		}
		j, _ := json.Marshal(res)
		fmt.Println(string(j))
	}
}
